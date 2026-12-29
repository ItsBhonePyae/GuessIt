package MainApp.question;

/**
 * Failure of a live provider call or of the candidate pipeline. When the
 * provider is down/rate-limited after retries {@link #unavailable()} is true,
 * so the caller can show "This mode is temporarily unavailable" instead of
 * building anything from the database.
 */
public class ProviderException extends Exception {

    private final boolean unavailable;
    private final String provider;

    public ProviderException(String message) {
        this(message, null, false, null);
    }

    public ProviderException(String message, Throwable cause) {
        this(message, null, false, cause);
    }

    public ProviderException(String message, String provider, boolean unavailable) {
        this(message, provider, unavailable, null);
    }

    public ProviderException(String message, String provider, boolean unavailable,
                             Throwable cause) {
        super(message, cause);
        this.provider = provider == null ? "" : provider;
        this.unavailable = unavailable;
    }

    public boolean unavailable() {
        return unavailable;
    }

    public String provider() {
        return provider;
    }
}
