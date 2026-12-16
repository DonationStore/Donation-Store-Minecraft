package net.donationstore.enums;

/**
 * How the webstore identifies players.
 */
public enum WebstoreMode {
    /** By the UUID of their Minecraft account. */
    ONLINE,
    /** By their username. */
    OFFLINE,
    /** The webstore did not say, or sent a type this version does not know. */
    UNKNOWN;

    public static WebstoreMode fromType(String webstoreType) {
        if ("ON".equals(webstoreType)) {
            return ONLINE;
        }
        return "OFF".equals(webstoreType) ? OFFLINE : UNKNOWN;
    }
}
