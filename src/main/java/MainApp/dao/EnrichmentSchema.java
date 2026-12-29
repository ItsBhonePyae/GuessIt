package MainApp.dao;

import MainApp.admin.dao.ContentSchema;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;

/**
 * Idempotent migration for the metadata enrichment, confirmed provider id,
 * sync-job and content-scoped live-search question cache tables.
 *
 * <p>The application runs this once at first use so an existing database keeps
 * working without a manual migration. A matching SQL script lives in
 * {@code database/migrations/001_content_enrichment.sql} for DBAs who prefer
 * applying migrations by hand.</p>
 */
public final class EnrichmentSchema {

    private static volatile boolean ready;

    private EnrichmentSchema() {
    }

    public static void ensure(Connection connection) throws SQLException {
        if (ready) {
            return;
        }
        synchronized (EnrichmentSchema.class) {
            if (ready) {
                return;
            }
            ContentSchema.ensure(connection);
            addColumn(connection, "content", "is_question_eligible",
                    "TINYINT NOT NULL DEFAULT 1");
            // Kept in sync with AssetAdminDao.ensureDeletedAt so enrichment
            // queries can safely exclude soft-deleted and cleared rows.
            addColumn(connection, "content", "deleted_at", "TIMESTAMP NULL DEFAULT NULL");
            addColumn(connection, "content", "cleared_at", "TIMESTAMP NULL DEFAULT NULL");

            createExternalIds(connection);
            createTags(connection);
            createRelations(connection);
            createSyncJobs(connection);
            createManualDistractors(connection);
            createQuestionCache(connection);
            ensureManualOptionProvider(connection);
            if (tableExists(connection, "game_round")) {
                addColumn(connection, "game_round", "cache_id", "BIGINT NULL DEFAULT NULL");
                addColumn(connection, "game_round", "presented_order",
                        "VARCHAR(32) NULL DEFAULT NULL");
            }
            execute(connection, "DROP TABLE IF EXISTS content_similarity");
            backfillLegacyTmdbIds(connection);
            ensureGenreUniqueKey(connection);
            ready = true;
        }
    }

    private static void createExternalIds(Connection c) throws SQLException {
        execute(c, """
                CREATE TABLE IF NOT EXISTS content_external_id (
                    external_id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    content_id INT NOT NULL,
                    provider ENUM('tmdb','genius','itunes','wikidata') NOT NULL,
                    external_value VARCHAR(100) NOT NULL,
                    external_url VARCHAR(500) NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    UNIQUE KEY uq_provider_external (provider, external_value),
                    UNIQUE KEY uq_content_provider (content_id, provider),
                    CONSTRAINT fk_external_content FOREIGN KEY (content_id)
                        REFERENCES content(content_id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                """);
    }

    private static void createTags(Connection c) throws SQLException {
        execute(c, """
                CREATE TABLE IF NOT EXISTS content_tag (
                    tag_id INT AUTO_INCREMENT PRIMARY KEY,
                    content_type ENUM('movie','song','celebrity') NOT NULL,
                    tag_name VARCHAR(100) NOT NULL,
                    tag_category ENUM('theme','mood','keyword','profession','characteristic') NOT NULL,
                    UNIQUE KEY uq_tag (content_type, tag_name, tag_category)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                """);
        execute(c, """
                CREATE TABLE IF NOT EXISTS content_tag_map (
                    content_id INT NOT NULL,
                    tag_id INT NOT NULL,
                    PRIMARY KEY (content_id, tag_id),
                    CONSTRAINT fk_tag_map_content FOREIGN KEY (content_id)
                        REFERENCES content(content_id) ON DELETE CASCADE,
                    CONSTRAINT fk_tag_map_tag FOREIGN KEY (tag_id)
                        REFERENCES content_tag(tag_id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                """);
    }

    private static void createRelations(Connection c) throws SQLException {
        execute(c, """
                CREATE TABLE IF NOT EXISTS content_relation (
                    relation_id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    source_content_id INT NOT NULL,
                    target_content_id INT NOT NULL,
                    relation_type ENUM(
                        'directed_by','acted_in','performed_by','written_by',
                        'featured_artist','collaborated_with','related_to'
                    ) NOT NULL,
                    UNIQUE KEY uq_relation (source_content_id, target_content_id, relation_type),
                    CONSTRAINT fk_relation_source FOREIGN KEY (source_content_id)
                        REFERENCES content(content_id) ON DELETE CASCADE,
                    CONSTRAINT fk_relation_target FOREIGN KEY (target_content_id)
                        REFERENCES content(content_id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                """);
    }

    private static void createSyncJobs(Connection c) throws SQLException {
        execute(c, """
                CREATE TABLE IF NOT EXISTS api_sync_job (
                    job_id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    content_id INT NULL,
                    provider ENUM('tmdb','genius','itunes','wikidata') NOT NULL,
                    job_type VARCHAR(50) NOT NULL,
                    job_status ENUM('pending','processing','completed','failed')
                        NOT NULL DEFAULT 'pending',
                    attempts INT NOT NULL DEFAULT 0,
                    error_message TEXT NULL,
                    scheduled_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    completed_at TIMESTAMP NULL DEFAULT NULL,
                    KEY idx_job_queue (job_status, scheduled_at),
                    CONSTRAINT fk_sync_job_content FOREIGN KEY (content_id)
                        REFERENCES content(content_id) ON DELETE SET NULL
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                """);
    }

    private static void createManualDistractors(Connection c) throws SQLException {
        execute(c, """
                CREATE TABLE IF NOT EXISTS content_manual_distractor (
                    content_id INT NOT NULL,
                    position TINYINT NOT NULL,
                    title VARCHAR(255) NOT NULL,
                    PRIMARY KEY (content_id, position),
                    CHECK (position BETWEEN 1 AND 5),
                    CONSTRAINT fk_manual_distractor_content FOREIGN KEY (content_id)
                        REFERENCES content (content_id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                """);
    }

    private static void ensureManualOptionProvider(Connection c) throws SQLException {
        String columnType = null;
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COLUMN_TYPE
                  FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE()
                   AND TABLE_NAME = 'question_cache_option'
                   AND COLUMN_NAME = 'provider'
                 LIMIT 1
                """)) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    columnType = rs.getString(1);
                }
            }
        }
        if (columnType == null
                || columnType.toLowerCase(Locale.ROOT).contains("'manual'")) {
            return;
        }
        execute(c, "ALTER TABLE question_cache_option MODIFY COLUMN provider "
                + "ENUM('tmdb','genius','itunes','wikidata','manual') NOT NULL");
    }

    private static void createQuestionCache(Connection c) throws SQLException {
        // Replace the old shared/JSON cache and the earlier match-scoped
        // single-use cache with persistent content-scoped rows.
        if (tableExists(c, "question_cache")
                && (!columnExists(c, "question_cache", "content_id")
                    || !columnExists(c, "question_cache", "variant_number")
                    || !columnExists(c, "question_cache", "is_active")
                    || !columnExists(c, "question_cache", "deleted_at")
                    || columnExists(c, "question_cache", "match_id")
                    || columnExists(c, "question_cache", "correct_content_id"))) {
            execute(c, "DROP TABLE IF EXISTS question_cache_option");
            execute(c, "DROP TABLE IF EXISTS question_cache");
        }
        execute(c, """
                CREATE TABLE IF NOT EXISTS question_cache (
                    cache_id BIGINT NOT NULL AUTO_INCREMENT,
                    content_id INT NOT NULL,
                    variant_number INT NOT NULL DEFAULT 1,
                    difficulty ENUM('easy','medium','hard') NOT NULL,
                    correct_position TINYINT NOT NULL,
                    generator_version VARCHAR(50) NOT NULL DEFAULT 'live-search-v1',
                    is_active TINYINT(1) NOT NULL DEFAULT 1,
                    deleted_at DATETIME NULL DEFAULT NULL,
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                        ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (cache_id),
                    KEY idx_cache_content_state (content_id, is_active, deleted_at),
                    CHECK (correct_position BETWEEN 1 AND 6),
                    FOREIGN KEY (content_id) REFERENCES content (content_id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                """);
        execute(c, """
                CREATE TABLE IF NOT EXISTS question_cache_option (
                    cache_id BIGINT NOT NULL,
                    option_position TINYINT NOT NULL,
                    title VARCHAR(255) NOT NULL,
                    subtitle VARCHAR(255) DEFAULT NULL,
                    provider ENUM('tmdb','genius','itunes','wikidata','manual') NOT NULL,
                    external_value VARCHAR(64) NOT NULL,
                    PRIMARY KEY (cache_id, option_position),
                    UNIQUE KEY uq_option (cache_id, provider, external_value),
                    CHECK (option_position BETWEEN 1 AND 6),
                    FOREIGN KEY (cache_id) REFERENCES question_cache (cache_id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
                """);
    }

    private static boolean tableExists(Connection c, String table) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT 1 FROM information_schema.TABLES
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? LIMIT 1
                """)) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Copies legacy content.tmdb_id values into the generalized provider table. */
    private static void backfillLegacyTmdbIds(Connection c) throws SQLException {
        if (!columnExists(c, "content", "tmdb_id")) {
            return;
        }
        try (Statement s = c.createStatement()) {
            s.executeUpdate("""
                    INSERT IGNORE INTO content_external_id
                        (content_id, provider, external_value, external_url)
                    SELECT content_id, 'tmdb', CAST(tmdb_id AS CHAR),
                           CONCAT('https://www.themoviedb.org/movie/', tmdb_id)
                      FROM content
                     WHERE tmdb_id IS NOT NULL AND tmdb_id > 0
                    """);
        }
    }

    /**
     * The old schema made genre_name globally unique. Songs and movies should be
     * allowed to share a genre label, so the constraint becomes
     * (content_type, genre_name). Duplicate rows are merged first.
     */
    private static void ensureGenreUniqueKey(Connection c) throws SQLException {
        if (!columnExists(c, "genre", "content_type")) {
            return;
        }
        if (indexExists(c, "genre", "uq_genre_type_name")) {
            return;
        }
        mergeDuplicateGenres(c);
        String oldIndex = globalGenreNameIndex(c);
        if (oldIndex != null) {
            try (Statement s = c.createStatement()) {
                s.executeUpdate("ALTER TABLE genre DROP INDEX `"
                        + oldIndex.replace("`", "``") + "`");
            }
        }
        try (Statement s = c.createStatement()) {
            s.executeUpdate("ALTER TABLE genre ADD UNIQUE KEY uq_genre_type_name "
                    + "(content_type, genre_name)");
        }
    }

    private static void mergeDuplicateGenres(Connection c) throws SQLException {
        record Dup(String type, String name, int keepId) { }
        java.util.List<Dup> dups = new java.util.ArrayList<>();
        try (Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("""
                     SELECT content_type, genre_name, MIN(genre_id)
                       FROM genre
                      WHERE genre_name IS NOT NULL
                      GROUP BY content_type, genre_name
                     HAVING COUNT(*) > 1
                     """)) {
            while (rs.next()) {
                dups.add(new Dup(rs.getString(1), rs.getString(2), rs.getInt(3)));
            }
        }
        for (Dup dup : dups) {
            java.util.List<Integer> extras = new java.util.ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT genre_id FROM genre
                     WHERE content_type = ? AND genre_name = ? AND genre_id <> ?
                    """)) {
                ps.setString(1, dup.type());
                ps.setString(2, dup.name());
                ps.setInt(3, dup.keepId());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        extras.add(rs.getInt(1));
                    }
                }
            }
            for (int extra : extras) {
                try (PreparedStatement move = c.prepareStatement("""
                        INSERT IGNORE INTO content_genre (content_id, genre_id)
                        SELECT content_id, ? FROM content_genre WHERE genre_id = ?
                        """)) {
                    move.setInt(1, dup.keepId());
                    move.setInt(2, extra);
                    move.executeUpdate();
                }
                try (PreparedStatement delMap = c.prepareStatement(
                        "DELETE FROM content_genre WHERE genre_id = ?")) {
                    delMap.setInt(1, extra);
                    delMap.executeUpdate();
                }
                try (PreparedStatement del = c.prepareStatement(
                        "DELETE FROM genre WHERE genre_id = ?")) {
                    del.setInt(1, extra);
                    del.executeUpdate();
                }
            }
        }
    }

    private static String globalGenreNameIndex(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT INDEX_NAME
                  FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'genre'
                   AND NON_UNIQUE = 0
              GROUP BY INDEX_NAME
                HAVING GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) = 'genre_name'
                 LIMIT 1
                """)) {
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static boolean indexExists(Connection c, String table, String index)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT 1 FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?
                   AND INDEX_NAME = ? LIMIT 1
                """)) {
            ps.setString(1, table);
            ps.setString(2, index);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void addColumn(Connection c, String table, String column, String definition)
            throws SQLException {
        if (columnExists(c, table, column)) {
            return;
        }
        try (Statement s = c.createStatement()) {
            s.executeUpdate("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` "
                    + definition);
        }
    }

    private static boolean columnExists(Connection c, String table, String column)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?
                   AND COLUMN_NAME = ? LIMIT 1
                """)) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void execute(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.executeUpdate(sql);
        }
    }
}
