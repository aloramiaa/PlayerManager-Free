package dev.aloramia.playermanager.compat;

/** Small text helpers shared by the cross-version item codec. */
public final class TextCompat {

    private TextCompat() {
    }

    /** Removes legacy section-sign formatting codes from item names and lore. */
    public static String stripLegacyColors(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char current = raw.charAt(i);
            if (current == '\u00a7' && i + 1 < raw.length()) {
                i++;
                continue;
            }
            out.append(current);
        }
        return out.toString();
    }
}
