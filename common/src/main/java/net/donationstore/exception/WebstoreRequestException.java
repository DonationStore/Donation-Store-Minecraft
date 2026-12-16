package net.donationstore.exception;

/**
 * A request to the webstore API failed. The message is safe to show to players.
 */
public class WebstoreRequestException extends ClientException {

    public enum Type {
        AUTHENTICATION,
        VALIDATION,
        RATE_LIMIT,
        SERVER,
        TRANSPORT,
        TIMEOUT,
        CANCELLED,
        PARSE
    }

    private final Type type;
    private final long retryAfterSeconds;

    public WebstoreRequestException(Type type, String message) {
        this(type, message, 0);
    }

    public WebstoreRequestException(Type type, String message, long retryAfterSeconds) {
        super(message);
        this.type = type;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public WebstoreRequestException(Type type, String message, Throwable cause) {
        super(message, cause);
        this.type = type;
        this.retryAfterSeconds = 0;
    }

    public Type getType() {
        return type;
    }

    /**
     * @return how long the webstore asked to wait before the next request, or 0 when it did not ask
     */
    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
