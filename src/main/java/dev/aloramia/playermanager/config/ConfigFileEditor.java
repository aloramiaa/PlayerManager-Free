package dev.aloramia.playermanager.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Edits {@code config.yml} in place, changing only the value of a key.
 *
 * <p>The panel settings editor must not destroy the file: the shipped
 * config.yml is heavily commented and server owners add their own notes, so
 * a full YAML re-serialization (Bukkit's {@code saveConfig} drops comments)
 * is not acceptable. This editor walks the file line by line, finds the
 * exact key at any nesting depth, replaces its value and keeps indentation,
 * trailing comments and everything else byte-for-byte. Block-style lists
 * ({@code key:} followed by {@code - item} lines) are recognised and
 * replaced with a one-line flow sequence. Writes are atomic.</p>
 *
 * <p>The plugin itself never re-saves config.yml after startup, so editing
 * the file under a running server is safe; the plugin picks the values up
 * on the next restart.</p>
 */
public final class ConfigFileEditor {

    /** A section header found while walking: its indentation text and name. */
    private record Frame(String indent, String name) {
    }

    private final Path file;

    public ConfigFileEditor(Path file) {
        this.file = file;
    }

    /**
     * Sets {@code dottedKey} (e.g. {@code skins.history.enabled}) to a scalar
     * or list value. Booleans, numbers, modes and choices are written bare;
     * text values are quoted; lists become one-line flow sequences. Throws
     * when the key is not present in the file — the caller decides how to
     * surface that.
     */
    public synchronized void setValue(String dottedKey, Object value) {
        if (dottedKey == null || !dottedKey.matches("[a-z0-9-]+(\\.[a-z0-9-]+)*")) {
            throw new IllegalArgumentException("Not a settings key: " + dottedKey);
        }
        String[] parts = dottedKey.split("\\.");
        List<String> lines;
        try {
            lines = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read config.yml: " + e.getMessage(), e);
        }

        int[] span = findKeySpan(lines, parts);
        if (span == null) {
            throw new IllegalArgumentException("Key not found in config.yml: " + dottedKey);
        }

        String firstLine = lines.get(span[0]);
        String indent = firstLine.substring(0, firstLine.length() - firstLine.stripLeading().length());
        String trimmed = firstLine.trim();
        String name = trimmed.substring(0, trimmed.indexOf(':')).trim();
        String newLine = rebuild(firstLine, indent, name, value);
        // Replace the whole span: the key line plus any block-list items.
        lines.subList(span[0], span[1]).clear();
        lines.add(span[0], newLine);
        write(lines);
    }

    /** True when {@code dottedKey} exists (leaf value or block list) in the lines. */
    public static boolean containsKey(List<String> lines, String dottedKey) {
        return findKeySpan(lines, dottedKey.split("\\.")) != null;
    }

    /**
     * True when {@code dottedKey} exists in the file on disk. Lets callers
     * validate a whole batch of keys before writing any of them (a settings
     * save must never half-apply).
     */
    public synchronized boolean hasKey(String dottedKey) {
        if (dottedKey == null || !dottedKey.matches("[a-z0-9-]+(\\.[a-z0-9-]+)*")) {
            return false;
        }
        try {
            return containsKey(Files.readAllLines(file, StandardCharsets.UTF_8), dottedKey);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Locates a section by its path (e.g. {@code skins.history}).
     *
     * @return {@code {headerLineIndex, bodyEndIndexExclusive}} where the body
     *         end is the first following line with an indent &lt;= the header's
     *         (blank/comment lines excluded), or the file end; or null when
     *         the section does not exist.
     */
    public static int[] findSection(List<String> lines, String[] path) {
        List<Frame> stack = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            String indent = line.substring(0, line.length() - line.stripLeading().length());
            popToDepth(stack, indent);
            int colon = trimmed.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String name = trimmed.substring(0, colon).trim();
            String rest = trimmed.substring(colon + 1).trim();
            boolean isSection = rest.isEmpty() || rest.startsWith("#");
            if (isSection && pathMatches(stack, name, path)) {
                int end = lines.size();
                for (int j = i + 1; j < lines.size(); j++) {
                    String next = lines.get(j);
                    String nextTrimmed = next.trim();
                    if (nextTrimmed.isEmpty() || nextTrimmed.startsWith("#")) {
                        continue;
                    }
                    int nextIndent = next.length() - next.stripLeading().length();
                    if (nextIndent <= indent.length()) {
                        end = j;
                        break;
                    }
                }
                return new int[] { i, end };
            }
            if (isSection) {
                stack.add(new Frame(indent, name));
            }
        }
        return null;
    }

    /** Formats a scalar (or list) the way the shipped config.yml writes it. */
    static String formatValue(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Boolean bool) {
            return bool ? "true" : "false";
        }
        if (value instanceof Double doubleValue) {
            if (doubleValue == Math.floor(doubleValue) && !doubleValue.isInfinite()) {
                return String.valueOf(doubleValue.longValue());
            }
            return String.valueOf(doubleValue);
        }
        if (value instanceof Number number) {
            return number.toString();
        }
        if (value instanceof List<?> list) {
            // Flow-style sequence on one line: keeps the editor's in-place
            // rewriting simple and Bukkit reads it back as a list.
            StringBuilder out = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) {
                    out.append(", ");
                }
                Object element = list.get(i);
                out.append(element instanceof Number || element instanceof Boolean
                        ? element.toString()
                        : plainOrQuote(String.valueOf(element)));
            }
            return out.append("]").toString();
        }
        return plainOrQuote(String.valueOf(value));
    }

    /**
     * Safe plain scalars (modes like {@code auto}, booleans like
     * {@code true}, IPs like {@code 127.0.0.1}) stay bare to match the
     * shipped config style; anything with YAML-significant characters
     * (colons, spaces, quotes, ...) is quoted.
     */
    private static String plainOrQuote(String text) {
        if (!text.isEmpty() && text.matches("[A-Za-z0-9_][A-Za-z0-9_./-]*")) {
            return text;
        }
        return quote(text);
    }

    /** Lowercases and trims a mode-like value, matching PluginConfig's parsing. */
    public static String normalizeMode(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private void write(List<String> lines) {
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.write(temp, lines, StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not write config.yml: " + e.getMessage(), e);
        }
    }

    /**
     * Finds the line span of a key: a single leaf line, or a block-list key
     * plus its {@code - item} lines. Returns {@code {start, endExclusive}} or
     * null when the key does not exist.
     */
    private static int[] findKeySpan(List<String> lines, String[] path) {
        List<Frame> stack = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            String indent = line.substring(0, line.length() - line.stripLeading().length());
            popToDepth(stack, indent);
            int colon = trimmed.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String name = trimmed.substring(0, colon).trim();
            String rest = trimmed.substring(colon + 1).trim();
            boolean sectionLike = rest.isEmpty() || rest.startsWith("#");
            if (sectionLike && pathMatches(stack, name, path)) {
                // A key with an empty value is either a section header or a
                // block-style list — block items decide.
                int end = blockListEnd(lines, i, indent.length());
                if (end > i + 1) {
                    return new int[] { i, end };
                }
                stack.add(new Frame(indent, name));
                continue;
            }
            if (!sectionLike && pathMatches(stack, name, path)) {
                return new int[] { i, i + 1 };
            }
            if (sectionLike) {
                stack.add(new Frame(indent, name));
            }
        }
        return null;
    }

    /** End (exclusive) of the block-list items following a header line. */
    private static int blockListEnd(List<String> lines, int headerIndex, int headerIndent) {
        int end = headerIndex + 1;
        for (int j = headerIndex + 1; j < lines.size(); j++) {
            String next = lines.get(j);
            String nextTrimmed = next.trim();
            if (nextTrimmed.isEmpty() || nextTrimmed.startsWith("#")) {
                continue;
            }
            int nextIndent = next.length() - next.stripLeading().length();
            if (nextIndent <= headerIndent || !nextTrimmed.startsWith("- ")) {
                break;
            }
            end = j + 1;
        }
        return end;
    }

    private static void popToDepth(List<Frame> stack, String indent) {
        while (!stack.isEmpty() && stack.get(stack.size() - 1).indent().length() >= indent.length()) {
            stack.remove(stack.size() - 1);
        }
    }

    /** True when the active section frames plus {@code name} equal {@code path}. */
    private static boolean pathMatches(List<Frame> stack, String name, String[] path) {
        if (stack.size() + 1 != path.length) {
            return false;
        }
        for (int i = 0; i < path.length - 1; i++) {
            if (!stack.get(i).name().equals(path[i])) {
                return false;
            }
        }
        return path[path.length - 1].equals(name);
    }

    /** Rebuilds one line: indentation + key + new value, keeping any trailing comment. */
    private static String rebuild(String line, String indent, String key, Object value) {
        String trimmed = line.trim();
        int colon = trimmed.indexOf(':');
        String rest = trimmed.substring(colon + 1);
        String trailingComment = "";
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            trailingComment = rest.substring(hash).trim();
        }
        String commentPart = trailingComment.isEmpty() ? "" : " " + trailingComment;
        return indent + key + ": " + formatValue(value) + commentPart;
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}