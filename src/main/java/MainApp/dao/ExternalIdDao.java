package MainApp.dao;

import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Set;

/** Database access for {@code content_external_id} provider identifiers. */
public final class ExternalIdDao {

    public static final Set<String> PROVIDERS =
            Set.of("tmdb", "genius", "itunes", "wikidata");

    private ExternalIdDao() {
    }

    /**
     * Links a provider identifier to a content row. Returns false when another
     * content row already owns the provider identifier (never merge silently).
     */
    public static boolean link(int contentId, String provider, String externalValue,
                               String externalUrl) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return link(c, contentId, provider, externalValue, externalUrl);
        }
    }

    public static boolean link(Connection c, int contentId, String provider,
                               String externalValue, String externalUrl)
            throws SQLException {
        String p = normalizeProvider(provider);
        String value = externalValue == null ? "" : externalValue.trim();
        if (p == null || value.isEmpty()) {
            return false;
        }
        Integer owner = findContentId(c, p, value);
        if (owner != null && owner != contentId) {
            return false;
        }
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO content_external_id
                    (content_id, provider, external_value, external_url)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    external_value = VALUES(external_value),
                    external_url = VALUES(external_url)
                """)) {
            ps.setInt(1, contentId);
            ps.setString(2, p);
            ps.setString(3, value);
            if (externalUrl == null || externalUrl.isBlank()) {
                ps.setNull(4, java.sql.Types.VARCHAR);
            } else {
                ps.setString(4, externalUrl.trim());
            }
            ps.executeUpdate();
            return true;
        }
    }

    public static Integer findContentId(String provider, String externalValue)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return findContentId(c, provider, externalValue);
        }
    }

    public static Integer findContentId(Connection c, String provider, String externalValue)
            throws SQLException {
        String p = normalizeProvider(provider);
        String value = externalValue == null ? "" : externalValue.trim();
        if (p == null || value.isEmpty()) {
            return null;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT content_id FROM content_external_id "
                        + "WHERE provider = ? AND external_value = ? LIMIT 1")) {
            ps.setString(1, p);
            ps.setString(2, value);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        }
    }

    public static String findValue(int contentId, String provider) throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            return findValue(c, contentId, provider);
        }
    }

    public static String findValue(Connection c, int contentId, String provider)
            throws SQLException {
        String p = normalizeProvider(provider);
        if (p == null) {
            return null;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT external_value FROM content_external_id "
                        + "WHERE content_id = ? AND provider = ? LIMIT 1")) {
            ps.setInt(1, contentId);
            ps.setString(2, p);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static String normalizeProvider(String provider) {
        if (provider == null) {
            return null;
        }
        String p = provider.trim().toLowerCase(Locale.ROOT);
        return PROVIDERS.contains(p) ? p : null;
    }
}
