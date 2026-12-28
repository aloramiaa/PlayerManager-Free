package dev.aloramia.playermanager.moderation;

public enum PunishmentType {
    BAN("Ban"),
    TEMP_BAN("Temporary ban"),
    IP_BAN("IP ban"),
    MUTE("Mute"),
    WARN("Warning");

    private final String label;

    PunishmentType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /**
     * Whether an active punishment of this type stops the player from joining.
     */
    public boolean blocksJoin() {
        return this == BAN || this == TEMP_BAN || this == IP_BAN;
    }
}