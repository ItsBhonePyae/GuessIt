package MainApp.util;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class DBUtil {

    private static final String DEFAULT_URL =
            "jdbc:mysql://localhost:3306/java_project_guessit"
                    + "?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true";
    private static final String DEFAULT_USER = "root";
    private static final String DEFAULT_PASSWORD = "";

    static {
        try {
            // Makes DriverManager work on the plain classpath too, where the
            // JDBC service file is not always discovered automatically.
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException ignored) {
            // The service loader can still find the driver on the module path.
        }
    }

    private DBUtil() {
    }

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(
                value("db.url", "DB_URL", DEFAULT_URL),
                value("db.user", "DB_USER", DEFAULT_USER),
                value("db.password", "DB_PASSWORD", DEFAULT_PASSWORD));
    }

    private static String value(String propertyKey, String environmentKey, String fallback) {
        String value = System.getProperty(propertyKey);
        if (EnvConfig.present(value)) {
            return value.trim();
        }
        value = EnvConfig.os(environmentKey);
        if (EnvConfig.present(value)) {
            return value;
        }
        value = EnvConfig.dotenv(environmentKey);
        return EnvConfig.present(value) ? value : fallback;
    }

    public static boolean isAvailable() {
        try (Connection c = getConnection()) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
