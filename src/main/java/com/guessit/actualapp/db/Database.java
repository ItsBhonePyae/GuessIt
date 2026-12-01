package com.guessit.actualapp.db;

import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/**
 * MySQL connection factory for the test controllers.
 *
 * <p>Reads {@code /db.properties} from the classpath (same file the runtime app
 * uses) and falls back to the local defaults when a key is missing.</p>
 */
public final class Database {

    private static final String DEFAULT_URL =
        "jdbc:mysql://localhost:3306/java_project_guessit"
            + "?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true";
    private static final String DEFAULT_USER = "root";
    private static final String DEFAULT_PASSWORD = "";

    private static final Properties CONFIG = new Properties();

    static {
        try (InputStream in = Database.class.getResourceAsStream("/db.properties")) {
            if (in != null) {
                CONFIG.load(in);
            }
        } catch (Exception e) {
            System.err.println("[db] could not read db.properties: " + e.getMessage());
        }
        CONFIG.putIfAbsent("db.url", DEFAULT_URL);
        CONFIG.putIfAbsent("db.user", DEFAULT_USER);
        CONFIG.putIfAbsent("db.password", DEFAULT_PASSWORD);

        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException ignored) {
            // DriverManager also discovers it through the service loader.
        }
    }

    private Database() {
    }

    /** Opens a fresh connection to the GuessIt schema. */
    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(
            CONFIG.getProperty("db.url"),
            CONFIG.getProperty("db.user"),
            CONFIG.getProperty("db.password"));
    }

    /** True when MySQL answers on the configured URL. */
    public static boolean isOnline() {
        try (Connection c = getConnection()) {
            return c.isValid(2);
        } catch (Exception e) {
            return false;
        }
    }

    /** Connection string with the password stripped, handy for log messages. */
    public static String describe() {
        return CONFIG.getProperty("db.url") + " (user=" + CONFIG.getProperty("db.user") + ")";
    }
}
