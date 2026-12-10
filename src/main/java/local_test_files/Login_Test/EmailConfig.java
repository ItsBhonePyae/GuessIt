package local_test_files.Login_Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public class EmailConfig {

    private static final Properties props = new Properties();

    static {
        try (InputStream input =
                     EmailConfig.class.getResourceAsStream(
                             "/email.properties")) {

            if (input == null) {
                throw new IllegalStateException(
                        "email.properties not found"
                );
            }

            props.load(input);

        } catch (IOException e) {
            throw new RuntimeException(
                    "Could not load email configuration", e
            );
        }
    }

    public static String getEmail() {
        return props.getProperty("email");
    }

    public static String getAppPassword() {
        return props.getProperty("app.password");
    }
}
