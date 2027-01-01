package dev.aloramia.playermanager.web;

import com.sun.net.httpserver.HttpExchange;
import dev.aloramia.playermanager.compat.ThreadCompat;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class WebServer {

    private static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "img-src 'self' data: blob:",
            "style-src 'self' 'unsafe-inline'",
            "script-src 'self'",
            "font-src 'self'",
            "connect-src 'self'",
            "object-src 'none'",
            "base-uri 'self'",
            "frame-ancestors 'none'",
            "form-action 'self'");

    private static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry("html", "text/html; charset=utf-8"),
            Map.entry("css", "text/css; charset=utf-8"),
            Map.entry("js", "text/javascript; charset=utf-8"),
            Map.entry("mjs", "text/javascript; charset=utf-8"),
            Map.entry("json", "application/json; charset=utf-8"),
            Map.entry("png", "image/png"),
            Map.entry("svg", "image/svg+xml"),
            Map.entry("ico", "image/x-icon"),
            Map.entry("woff2", "font/woff2"),
            Map.entry("txt", "text/plain; charset=utf-8"),
            Map.entry("map", "application/json; charset=utf-8"),
            Map.entry("webmanifest", "application/manifest+json")
    );

    private final String bindAddress;
    private final int requestedPort;
    private final Router router;
    private final Path iconsDir;
    private final Logger logger;

    private HttpServer server;
    private ExecutorService executor;

    public WebServer(String bindAddress, int port, Router router, Logger logger) {
        this(bindAddress, port, router, null, logger);
    }

    public WebServer(String bindAddress, int port, Router router, Path iconsDir, Logger logger) {
        this.bindAddress = bindAddress;
        this.requestedPort = port;
        this.router = router;
        this.iconsDir = iconsDir == null ? null : iconsDir.toAbsolutePath().normalize();
        this.logger = logger;
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }
        InetSocketAddress address = new InetSocketAddress(bindAddress, requestedPort);
        if (address.isUnresolved()) {
            throw new IOException("web.bind address could not be resolved: \"" + bindAddress + "\""
                    + " (web.bind takes only the address, e.g. \"127.0.0.1\" or \"0.0.0.0\";"
                    + " the port goes in web.port)");
        }
        server = HttpServer.create(address, 0);
        executor = ThreadCompat.newPerTaskExecutor("PlayerManager-Free-Web-");
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
    }

    public int port() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void handle(HttpExchange exchange) {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        String path = exchange.getRequestURI().getPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        }

        try {
            Response response;
            if (path.equals("/api") || path.startsWith("/api/")) {
                response = router.dispatch(exchange);
            } else if (method.equals("GET") || method.equals("HEAD")) {
                response = serveStatic(path);
            } else {
                response = Response.error(405, "method_not_allowed", "Method not allowed.");
            }
            write(exchange, response, method.equals("HEAD"));
        } catch (Throwable failure) {
            Throwable cause = failure;
            while (cause instanceof Router.HandlerFailure && cause.getCause() != null) {
                cause = cause.getCause();
            }
            logger.log(Level.SEVERE, "Panel request failed: " + method + " " + path, cause);
            try {
                write(exchange, Response.error(500, "internal_error", "Something went wrong on the server."), false);
            } catch (IOException ignored) {
                // The client is already gone.
            }
        } finally {
            exchange.close();
        }
    }

    private void write(HttpExchange exchange, Response response, boolean headOnly) throws IOException {
        // Response headers first, security headers last: the security baseline
        // can never be weakened by a route-level header.
        Map<String, String> headers = new LinkedHashMap<>(response.headers());
        headers.put("X-Content-Type-Options", "nosniff");
        headers.put("X-Frame-Options", "DENY");
        headers.put("Referrer-Policy", "no-referrer");
        headers.put("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        headers.put("Cross-Origin-Opener-Policy", "same-origin");
        headers.put("Cross-Origin-Resource-Policy", "same-origin");
        headers.put("Content-Security-Policy", CONTENT_SECURITY_POLICY);
        if (response.status() != 204 && response.status() != 304 && response.contentType() != null) {
            headers.put("Content-Type", response.contentType());
        }

        for (Map.Entry<String, String> header : headers.entrySet()) {
            exchange.getResponseHeaders().set(header.getKey(), header.getValue());
        }

        if (response.stream() != null) {
            exchange.sendResponseHeaders(response.status(), 0);
            try {
                response.stream().write(exchange);
            } catch (IOException ignored) {
                // The client disconnected mid-stream.
            }
            return;
        }

        if (response.status() == 204 || response.status() == 304 || headOnly) {
            exchange.sendResponseHeaders(response.status(), -1);
            return;
        }

        byte[] body = response.body();
        exchange.sendResponseHeaders(response.status(), body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private Response serveStatic(String rawPath) {
        if (rawPath.contains("..") || rawPath.contains("\\") || rawPath.indexOf('\0') >= 0) {
            return Response.error(404, "not_found", "Not found.");
        }

        String path = rawPath.equals("/") ? "/index.html" : rawPath;
        if (path.startsWith("/icons/")) {
            byte[] iconData = readIcon(path.substring("/icons/".length()));
            if (iconData == null) {
                return Response.error(404, "not_found", "Not found.");
            }
            String extension = extensionOf(path);
            String contentType = CONTENT_TYPES.getOrDefault(extension, "application/octet-stream");
            String cache = path.equals("/icons/index.json") ? "no-cache" : "public, max-age=86400";
            return Response.bytes(200, contentType, iconData, cache);
        }
        byte[] data = readResource("web" + path);
        boolean spaFallback = false;

        if (data == null) {
            String lastSegment = path.substring(path.lastIndexOf('/') + 1);
            boolean looksLikeFile = lastSegment.contains(".");
            if (looksLikeFile || path.startsWith("/api/")) {
                return Response.error(404, "not_found", "Not found.");
            }
            data = readResource("web/index.html");
            if (data == null) {
                return Response.error(404, "not_found", "Not found.");
            }
            path = "/index.html";
            spaFallback = true;
        }

        String extension = extensionOf(path);
        String contentType = CONTENT_TYPES.getOrDefault(extension, "application/octet-stream");
        String cacheControl;
        if (spaFallback || path.equals("/index.html")) {
            cacheControl = "no-cache";
        } else if (path.startsWith("/icons/")) {
            cacheControl = "public, max-age=86400";
        } else {
            cacheControl = "public, max-age=300";
        }
        return Response.bytes(200, contentType, data, cacheControl);
    }

    private byte[] readIcon(String relative) {
        if (iconsDir == null || relative.isEmpty()
                || relative.contains("/") || relative.contains("\\")
                || relative.contains("..") || relative.indexOf('\0') >= 0) {
            return null;
        }
        try {
            Path file = iconsDir.resolve(relative).normalize();
            if (!file.startsWith(iconsDir) || !Files.isRegularFile(file)) {
                return null;
            }
            return Files.readAllBytes(file);
        } catch (IOException e) {
            return null;
        }
    }

    private static byte[] readResource(String resourcePath) {
        ClassLoader loader = WebServer.class.getClassLoader();
        try (InputStream input = loader.getResourceAsStream(resourcePath)) {
            if (input == null) {
                return null;
            }
            return input.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }

    private static String extensionOf(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        if (dot <= slash || dot == path.length() - 1) {
            return "";
        }
        return path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
