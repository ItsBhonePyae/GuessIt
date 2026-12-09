package MainApp.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordPolicyTest {
    @Test
    void acceptsPasswordMeetingEveryRequirement() {
        assertTrue(PasswordPolicy.isValid("S0lid!Pass"));
    }

    @Test
    void rejectsPasswordsMissingStrengthRequirements() {
        assertFalse(PasswordPolicy.isValid("solid!pass"));
        assertFalse(PasswordPolicy.isValid("SolidPass1"));
        assertFalse(PasswordPolicy.isValid("Sh0rt!"));
        assertFalse(PasswordPolicy.isValid(null));
    }
}
