package net.donationstore.bukkit;

import org.bukkit.configuration.Configuration;

/**
 * An immutable copy of config.yml. It is made on the server thread, because Bukkit's configuration is not
 * thread-safe, and may then be read by any thread.
 */
public final class Settings {

    static final int DEFAULT_QUEUE_DELAY = 180;

    public final String secretKey;
    public final String webstoreApiLocation;
    public final int queueDelay;

    public Settings(String secretKey, String webstoreApiLocation, int queueDelay) {
        this.secretKey = secretKey;
        this.webstoreApiLocation = webstoreApiLocation;
        this.queueDelay = queueDelay;
    }

    static Settings from(Configuration config) {
        int queueDelay = config.getInt("queue_delay");
        return new Settings(
                config.getString("secret_key", ""),
                config.getString("webstore_api_location", ""),
                queueDelay > 0 ? queueDelay : DEFAULT_QUEUE_DELAY);
    }

    public boolean isConnected() {
        return !secretKey.trim().isEmpty() && !webstoreApiLocation.trim().isEmpty();
    }

    /**
     * Describes an exception for the server log, without the secret key.
     */
    public String describe(Exception exception) {
        return redact(exception.getCause() == null ? exception.toString() : exception + " caused by " + exception.getCause());
    }

    public String redact(String text) {
        return secretKey.isEmpty() ? text : text.replace(secretKey, "[secret key]");
    }
}
