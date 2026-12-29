package MainApp.api;

import java.io.IOException;

/**
 * A failed provider HTTP call. {@link #retryable()} tells the sync worker
 * whether retrying later could succeed (rate limit, transient server or
 * network errors) or not (bad credentials, unknown resource).
 */
public class ApiException extends IOException {

    private final int statusCode;
    private final boolean retryable;
    private final long retryAfterMillis;

    public ApiException(int statusCode, boolean retryable, String message) {
        this(statusCode, retryable, message, 0L, null);
    }

    public ApiException(int statusCode, boolean retryable, String message, Throwable cause) {
        this(statusCode, retryable, message, 0L, cause);
    }

    public ApiException(int statusCode, boolean retryable, String message,
                        long retryAfterMillis, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
        this.retryable = retryable;
        this.retryAfterMillis = Math.max(0L, retryAfterMillis);
    }

    public int statusCode() {
        return statusCode;
    }

    public boolean retryable() {
        return retryable;
    }

    public long retryAfterMillis() {
        return retryAfterMillis;
    }
}
