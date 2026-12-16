package net.donationstore.config;

import net.donationstore.exception.ClientException;
import net.donationstore.http.WebstoreConnection;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * The settings of the plugin. Immutable, so that a poll never sees a key and an API location which do not belong together.
 */
public final class PluginConfig {

    public static final int VERSION = 1;
    public static final int DEFAULT_QUEUE_DELAY = 180;
    public static final int MIN_QUEUE_DELAY = 5;
    public static final int MAX_QUEUE_DELAY = 86400;

    /** System property for development against a webstore without HTTPS. */
    public static final String ALLOW_HTTP_PROPERTY = "donationstore.allow-insecure-http";

    public static final PluginConfig DEFAULT = new PluginConfig("", "", DEFAULT_QUEUE_DELAY);

    private final String secretKey;
    private final String webstoreApiLocation;
    private final int queueDelay;

    PluginConfig(String secretKey, String webstoreApiLocation, int queueDelay) {
        this.secretKey = secretKey;
        this.webstoreApiLocation = webstoreApiLocation;
        this.queueDelay = queueDelay;
    }

    /**
     * @throws ClientException when the key or the API location is not usable. The message never contains either of
     *                         them, because the two are easily swapped.
     */
    public PluginConfig withConnection(String secretKey, String webstoreApiLocation) {
        return new PluginConfig(checkSecretKey(secretKey.trim()), normalizeLocation(webstoreApiLocation.trim()), queueDelay);
    }

    public PluginConfig withoutConnection() {
        return new PluginConfig("", "", queueDelay);
    }

    /** Checks settings which were read from a file. Both the key and the API location may be missing, but not one of them. */
    public PluginConfig validated() {
        return secretKey.isEmpty() && webstoreApiLocation.isEmpty() ? this : withConnection(secretKey, webstoreApiLocation);
    }

    public boolean isConnected() {
        return !secretKey.isEmpty() && !webstoreApiLocation.isEmpty();
    }

    public boolean isInsecure() {
        return webstoreApiLocation.startsWith("http://");
    }

    /**
     * @return null when the plugin is not connected to a webstore
     */
    public WebstoreConnection getConnection() {
        return WebstoreConnection.of(secretKey, webstoreApiLocation);
    }

    public String getSecretKey() {
        return secretKey;
    }

    public String getWebstoreApiLocation() {
        return webstoreApiLocation;
    }

    public int getQueueDelay() {
        return queueDelay;
    }

    /** Describes an exception for the log, without the secret key. */
    public String describe(Exception exception) {
        String message = exception instanceof ClientException ? exception.getMessage() : exception.toString();
        if (exception.getCause() != null) {
            message += ", caused by " + exception.getCause();
        }
        return redact(message);
    }

    /** Removes the secret key, which a webstore may repeat in its answer. */
    public String redact(String message) {
        return secretKey.isEmpty() ? message : String.valueOf(message).replace(secretKey, "[secret key]");
    }

    private static String checkSecretKey(String secretKey) {
        // Anything else can not be sent in an HTTP header
        if (!secretKey.matches("[\\x21-\\x7e]+")) {
            throw new ClientException("The secret key is empty or contains characters which are not allowed.");
        }
        return secretKey;
    }

    private static String normalizeLocation(String location) {
        URI uri;
        try {
            uri = new URI(location);
        } catch (URISyntaxException exception) {
            throw invalidLocation();
        }

        String scheme = String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT);
        if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !(scheme.equals("https") || scheme.equals("http"))) {
            throw invalidLocation();
        }
        if (scheme.equals("http") && !Boolean.getBoolean(ALLOW_HTTP_PROPERTY)) {
            throw new ClientException("The webstore API location must start with https://, or the secret key would be sent without encryption.");
        }
        return scheme + "://" + uri.getRawAuthority().toLowerCase(Locale.ROOT) + uri.getRawPath().replaceAll("/+$", "");
    }

    private static ClientException invalidLocation() {
        return new ClientException("The webstore API location is not valid. It must look like https://example.com/api");
    }
}
