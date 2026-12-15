package MainApp.util;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoogleAuthServiceTest {
    @Test
    void parsesVerifiedGoogleProfileAndEscapedText() throws Exception {
        Map<String, Object> response = GoogleAuthService.parseResponse(
                "{\"email\":\"viewer@example.com\",\"email_verified\":true,"
                        + "\"name\":\"Film\\u0020Fan\"}");

        assertEquals("viewer@example.com", response.get("email"));
        assertTrue((Boolean) response.get("email_verified"));
        assertEquals("Film Fan", response.get("name"));
    }

    @Test
    void rejectsMalformedProviderResponses() {
        assertThrows(IOException.class,
                () -> GoogleAuthService.parseResponse("{\"email_verified\": tru}"));
        assertThrows(IOException.class,
                () -> GoogleAuthService.parseResponse("[\"not an object\"]"));
    }
}
