package dev.aloramia.playermanager.console;

import java.util.ArrayList;
import java.util.List;

/**
 * Console presentation for the startup banner: the figlet "small" wordmark in
 * an ember gradient, plus the info block (name, version, panel URL, optional
 * one-time setup code). Truecolor ANSI is only emitted when a real console is
 * attached, so log files and service managers stay clean.
 */
public final class ConsoleBranding {

    /** figlet "small" font rendering of "PlayerManager" — 60 columns wide. */
    private static final String[] ART = {
        " ___ _                   __  __",
        "| _ \\ |__ _ _  _ ___ _ _|  \\/  |__ _ _ _  __ _ __ _ ___ _ _",
        "|  _/ / _` | || / -_) '_| |\\/| / _` | ' \\/ _` / _` / -_) '_|",
        "|_| |_\\__,_|\\_, \\___|_| |_|  |_\\__,_|_||_\\__,_\\__, \\___|_|",
        "            |__/                              |___/",
    };

    /** Ember gradient, light on top to deep on the bottom. */
    private static final int[][] ART_COLORS = {
        {255, 201, 168},
        {255, 177, 132},
        {255, 154, 99},
        {249, 129, 73},
        {239, 106, 51},
    };

    private static final int[] TEXT = {244, 244, 246};
    private static final int[] MUTED = {148, 148, 159};
    private static final int[] ACCENT = {255, 143, 94};
    private static final int[] SETUP_GREEN = {61, 220, 151};

    private ConsoleBranding() {
    }

    /**
     * Truecolor output only makes sense attached to a terminal. Gradle test
     * JVMs, nohup and service managers see plain text.
     */
    public static boolean colorSupported() {
        return System.console() != null;
    }

    public static String paint(String text, int[] color) {
        if (!colorSupported()) {
            return text;
        }
        return "\u001B[38;2;" + color[0] + ";" + color[1] + ";" + color[2] + "m" + text + "\u001B[0m";
    }

    public static String paintBold(String text, int[] color) {
        if (!colorSupported()) {
            return text;
        }
        return "\u001B[1;38;2;" + color[0] + ";" + color[1] + ";" + color[2] + "m" + text + "\u001B[0m";
    }

    /**
     * The full startup banner, ready to print line by line. {@code setupCode}
     * is null once the owner account exists.
     */
    public static List<String> banner(String version, String panelUrl, String minecraftVersion, String setupCode) {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < ART.length; i++) {
            lines.add(paint(ART[i], ART_COLORS[i]));
        }
        lines.add("");
        lines.add("  " + paintBold("PlayerManager-Free", TEXT)
                + paint("  v" + version, ACCENT)
                + paint("  ·  by aloramia  ·  Paper " + minecraftVersion, MUTED));
        lines.add("  " + paint("Panel:", MUTED) + "  " + paint(panelUrl, ACCENT));
        if (setupCode != null && !setupCode.isBlank()) {
            lines.add("  " + paint("Setup code:", MUTED) + "  "
                    + paintBold(setupCode, SETUP_GREEN));
        }
        lines.add("");
        return lines;
    }

    /** A short one-line announcement for updates and notices. */
    public static String notice(String text) {
        return paint("  " + text, TEXT);
    }

    public static String success(String text) {
        return paintBold("  ✔ " + text, SETUP_GREEN);
    }

    public static String warning(String text) {
        return paint("  ⚠ " + text, new int[] {251, 191, 90});
    }
}