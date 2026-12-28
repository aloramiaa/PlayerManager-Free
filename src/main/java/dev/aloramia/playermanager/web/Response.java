package dev.aloramia.playermanager.web;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public record Response(int status, String contentType, byte[] body, Map<String, String> headers, StreamWriter stream) {

    public Response {
        body = body == null ? new byte[0] : body;
        headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    public Response(int status, String contentType, byte[] body, Map<String, String> headers) {
        this(status, contentType, body, headers, null);
    }

    public static Response json(int status, Object value) {
        byte[] bytes = Json.GSON.toJson(value).getBytes(StandardCharsets.UTF_8);
        return new Response(status, "application/json; charset=utf-8", bytes, Map.of("Cache-Control", "no-store"));
    }

    public static Response error(int status, String code, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        return json(status, Map.of("error", error));
    }

    public static Response bytes(int status, String contentType, byte[] body, String cacheControl) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (cacheControl != null) {
            headers.put("Cache-Control", cacheControl);
        }
        return new Response(status, contentType, body, headers);
    }

    public static Response noContent() {
        return new Response(204, null, new byte[0], Map.of("Cache-Control", "no-store"));
    }

    public static Response notModified(Map<String, String> headers) {
        return new Response(304, null, new byte[0], headers);
    }

    public static Response stream(String contentType, Map<String, String> headers, StreamWriter writer) {
        return new Response(200, contentType, new byte[0], headers, writer);
    }

    public Response withHeader(String name, String value) {
        Map<String, String> merged = new LinkedHashMap<>(headers);
        merged.put(name, value);
        return new Response(status, contentType, body, merged, stream);
    }

    public Response withCookie(String cookie) {
        return withHeader("Set-Cookie", cookie);
    }

    @FunctionalInterface
    public interface StreamWriter {
        void write(HttpExchange exchange) throws IOException;
    }
}
