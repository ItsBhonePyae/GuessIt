package MainApp.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailServiceTest {
    @Test
    void rendersTheReferenceDesignForEveryOtpPurpose() {
        String[] purposes = {"email_verify", "password_reset", "two_factor"};
        String[] labels = {
                "YOUR VERIFICATION CODE",
                "YOUR PASSWORD RESET CODE",
                "YOUR SIGN-IN CODE"
        };
        String[] headings = {
                "Verify your email",
                "Reset your password",
                "Verify it's you"
        };

        for (int i = 0; i < purposes.length; i++) {
            String html = EmailService.htmlFor(purposes[i], "123456");

            assertTrue(html.contains("width=\"100%\""));
            assertTrue(html.contains("background-color:#F3F4F8"));
            assertTrue(html.contains("#6C63FF"));
            assertTrue(html.contains(headings[i]));
            assertTrue(html.contains(labels[i]));
            assertTrue(html.contains("123456"));
            assertTrue(html.contains("expires in 5 minutes"));
        }
    }
}
