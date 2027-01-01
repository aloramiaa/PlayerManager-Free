package dev.aloramia.playermanager.logs;

import java.text.MessageFormat;
import java.util.ArrayDeque;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

/**
 * In-memory ring buffer of this plugin's own log output, shown on the
 * Settings page ("plugin logs"). Bounded (500 entries), never persisted, and
 * strictly read-only — it cannot affect logging behaviour.
 */
public final class PluginLogRecorder extends Handler {

    /** One recorded log line. */
    public record Entry(long timeMillis, String level, String message) {
    }

    private static final int MAX_ENTRIES = 500;

    private final Object lock = new Object();
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();

    @Override
    public void publish(LogRecord record) {
        if (record == null) {
            return;
        }
        String text;
        try {
            Object[] parameters = record.getParameters();
            text = parameters == null || parameters.length == 0
                    ? record.getMessage()
                    : MessageFormat.format(record.getMessage(), parameters);
        } catch (RuntimeException e) {
            text = record.getMessage();
        }
        if (text == null) {
            return;
        }
        String level = record.getLevel() == null ? "INFO" : record.getLevel().getName();
        synchronized (lock) {
            entries.addLast(new Entry(record.getMillis(), level, text));
            while (entries.size() > MAX_ENTRIES) {
                entries.removeFirst();
            }
        }
    }

    @Override
    public void flush() {
        // No-op: entries are buffered in memory.
    }

    @Override
    public void close() {
        // No-op: the recorder lives as long as the plugin.
    }

    /** Snapshot of the recorded lines, oldest first. */
    public List<Entry> entries() {
        synchronized (lock) {
            return List.copyOf(entries);
        }
    }
}