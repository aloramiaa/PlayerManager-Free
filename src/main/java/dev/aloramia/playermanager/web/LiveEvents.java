package dev.aloramia.playermanager.web;

import dev.aloramia.playermanager.auth.SessionContext;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public final class LiveEvents implements AutoCloseable {

    private static final int MAX_SUBSCRIBERS = 64;
    private static final int QUEUE_CAPACITY = 64;
    private static final Object CLOSED = new Object();
    private static final long KEEPALIVE_SECONDS = 15;

    private final Set<Subscriber> subscribers = ConcurrentHashMap.newKeySet();
    private final Map<String, Set<Subscriber>> byToken = new ConcurrentHashMap<>();

    public Response stream(RequestContext context) {
        SessionContext session = context.requireSession();
        if (subscribers.size() >= MAX_SUBSCRIBERS) {
            throw new ApiException(429, "too_many_streams", "Too many live connections are open. Close another panel tab and try again.");
        }

        Subscriber subscriber = new Subscriber(session.tokenHash(), new LinkedBlockingQueue<>(QUEUE_CAPACITY));
        subscribers.add(subscriber);
        byToken.computeIfAbsent(session.tokenHash(), ignored -> ConcurrentHashMap.newKeySet()).add(subscriber);

        return Response.stream("text/event-stream; charset=utf-8", Map.of(
                "Cache-Control", "no-cache, no-transform",
                "X-Accel-Buffering", "no"
        ), exchange -> {
            try {
                OutputStream output = exchange.getResponseBody();
                writeFrame(output, "event: connected\ndata: {\"ok\":true}\n\n");
                while (true) {
                    Object message = subscriber.queue().poll(KEEPALIVE_SECONDS, TimeUnit.SECONDS);
                    if (message == CLOSED) {
                        break;
                    }
                    if (message == null) {
                        writeFrame(output, ": keepalive\n\n");
                    } else {
                        writeFrame(output, (String) message);
                    }
                }
            } catch (IOException e) {
                // Client went away.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                remove(subscriber);
            }
        });
    }

    public void send(String event, Object payload) {
        if (subscribers.isEmpty()) {
            return;
        }
        String frame = "event: " + event + "\ndata: " + Json.GSON.toJson(payload) + "\n\n";
        for (Subscriber subscriber : subscribers) {
            if (!subscriber.queue().offer(frame)) {
                subscriber.queue().poll();
                subscriber.queue().offer(frame);
            }
        }
    }

    public void closeSession(String tokenHash) {
        Set<Subscriber> sessionSubscribers = byToken.get(tokenHash);
        if (sessionSubscribers == null) {
            return;
        }
        for (Subscriber subscriber : sessionSubscribers) {
            forceClose(subscriber);
        }
    }

    private void forceClose(Subscriber subscriber) {
        if (!subscriber.queue().offer(CLOSED)) {
            subscriber.queue().poll();
            subscriber.queue().offer(CLOSED);
        }
    }

    private void remove(Subscriber subscriber) {
        subscribers.remove(subscriber);
        Set<Subscriber> sessionSubscribers = byToken.get(subscriber.tokenHash());
        if (sessionSubscribers != null) {
            sessionSubscribers.remove(subscriber);
            if (sessionSubscribers.isEmpty()) {
                byToken.remove(subscriber.tokenHash(), sessionSubscribers);
            }
        }
    }

    private static void writeFrame(OutputStream output, String frame) throws IOException {
        output.write(frame.getBytes(StandardCharsets.UTF_8));
        output.flush();
    }

    @Override
    public void close() {
        for (Subscriber subscriber : subscribers) {
            forceClose(subscriber);
        }
        subscribers.clear();
        byToken.clear();
    }

    private record Subscriber(String tokenHash, BlockingQueue<Object> queue) {
    }
}
