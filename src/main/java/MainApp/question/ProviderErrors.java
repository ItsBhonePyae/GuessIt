package MainApp.question;

import MainApp.api.ApiException;

import java.io.IOException;

/** Translates provider HTTP/IO failures into {@link ProviderException}. */
public final class ProviderErrors {

    private ProviderErrors() {
    }

    public static ProviderException translate(String provider, IOException error) {
        boolean unavailable = true;
        if (error instanceof ApiException api) {
            unavailable = api.retryable() || api.statusCode() == 0
                    || api.statusCode() == 429 || api.statusCode() >= 500;
        }
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            message = "Provider request failed.";
        }
        return new ProviderException(message, provider, unavailable, error);
    }

    public static ProviderException notFound(String provider, String message) {
        return new ProviderException(message, provider, false);
    }

    public static ProviderException insufficient(String provider, String message) {
        return new ProviderException(message, provider, false);
    }
}
