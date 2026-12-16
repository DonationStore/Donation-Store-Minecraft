package net.donationstore.http;

/**
 * The secret key and API location which belong together. Immutable, so nobody can see one without the other.
 */
public final class WebstoreConnection {

    private final String secretKey;
    private final String apiLocation;

    private WebstoreConnection(String secretKey, String apiLocation) {
        this.secretKey = secretKey;
        this.apiLocation = apiLocation;
    }

    /**
     * @return null when either value is missing, because the plugin is not connected to a webstore then
     */
    public static WebstoreConnection of(String secretKey, String apiLocation) {
        if (secretKey == null || secretKey.trim().isEmpty() || apiLocation == null || apiLocation.trim().isEmpty()) {
            return null;
        }
        return new WebstoreConnection(secretKey, apiLocation);
    }

    public String getSecretKey() {
        return secretKey;
    }

    public String getApiLocation() {
        return apiLocation;
    }
}
