package net.donationstore.exception;

/**
 * A purchased command which must not be run. The message names the problem, and never contains purchase data.
 */
public class RejectedCommandException extends Exception {
    public RejectedCommandException(String message) {
        super(message);
    }
}
