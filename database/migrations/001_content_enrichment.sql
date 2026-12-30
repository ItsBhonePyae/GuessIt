-- GuessIt content enrichment, live-search question cache and sync-job migration.
-- The application also applies this schema automatically from MainApp.dao.EnrichmentSchema;
-- this script is kept so DBAs can review or run the migration by hand.
-- Back up the database before running.
--
-- This migration replaces the old database-candidate / content_similarity /
-- database-built question pre-generation design with admin-side live provider
-- search stored as a persistent, content-scoped reusable question cache (see
-- GuessIt_Live_Search_Question_Cache_Guide.md).

-- Question eligibility flag used by the content-scoped cache and backfill jobs.
ALTER TABLE content ADD COLUMN is_question_eligible TINYINT NOT NULL DEFAULT 1;

-- Confirmed provider identity of playable content (movies, songs, celebrities).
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- Backfill legacy TMDB ids into the generalized provider table.
INSERT IGNORE INTO content_external_id (content_id, provider, external_value, external_url)
SELECT content_id, 'tmdb', CAST(tmdb_id AS CHAR),
       CONCAT('https://www.themoviedb.org/movie/', tmdb_id)
  FROM content
 WHERE tmdb_id IS NOT NULL AND tmdb_id > 0;

CREATE TABLE IF NOT EXISTS content_tag (
    tag_id INT AUTO_INCREMENT PRIMARY KEY,
    content_type ENUM('movie','song','celebrity') NOT NULL,
    tag_name VARCHAR(100) NOT NULL,
    tag_category ENUM('theme','mood','keyword','profession','characteristic') NOT NULL,
    UNIQUE KEY uq_tag (content_type, tag_name, tag_category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS content_tag_map (
    content_id INT NOT NULL,
    tag_id INT NOT NULL,
    PRIMARY KEY (content_id, tag_id),
    CONSTRAINT fk_tag_map_content FOREIGN KEY (content_id)
        REFERENCES content(content_id) ON DELETE CASCADE,
    CONSTRAINT fk_tag_map_tag FOREIGN KEY (tag_id)
        REFERENCES content_tag(tag_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- Optional admin-entered distractors. When rows exist, the asset's question
-- cache is built from these five wrong answers instead of a live provider search.
CREATE TABLE IF NOT EXISTS content_manual_distractor (
    content_id INT NOT NULL,
    position TINYINT NOT NULL,
    title VARCHAR(255) NOT NULL,
    PRIMARY KEY (content_id, position),
    CHECK (position BETWEEN 1 AND 5),
    CONSTRAINT fk_manual_distractor_content FOREIGN KEY (content_id)
        REFERENCES content (content_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- The previous question_cache stored JSON options, or match-scoped single-use
-- rows. Drop it and the obsolete similarity table, then recreate the persistent
-- content-scoped schema shared by all future matches.
DROP TABLE IF EXISTS question_cache_option;
DROP TABLE IF EXISTS question_cache;
DROP TABLE IF EXISTS content_similarity;

CREATE TABLE question_cache (
    cache_id BIGINT NOT NULL AUTO_INCREMENT,
    content_id INT NOT NULL,
    variant_number INT NOT NULL DEFAULT 1,
    difficulty ENUM('easy','medium','hard') NOT NULL,
    correct_position TINYINT NOT NULL,
    generator_version VARCHAR(50) NOT NULL DEFAULT 'live-search-v1',
    is_active TINYINT(1) NOT NULL DEFAULT 1,
    deleted_at DATETIME NULL DEFAULT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (cache_id),
    KEY idx_cache_content_state (content_id, is_active, deleted_at),
    CHECK (correct_position BETWEEN 1 AND 6),
    FOREIGN KEY (content_id) REFERENCES content (content_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- A served round records which shared cache row was used and the shuffled
-- option order shown to that player, so answers are validated against that
-- row without deleting it or storing duplicate cache rows.
ALTER TABLE game_round ADD COLUMN cache_id BIGINT NULL DEFAULT NULL;
ALTER TABLE game_round ADD COLUMN presented_order VARCHAR(32) NULL DEFAULT NULL;

CREATE TABLE question_cache_option (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- Genre label uniqueness is per content type. Duplicate (content_type, genre_name)
-- rows should be merged before adding uq_genre_type_name.
-- ALTER TABLE genre DROP INDEX genre_name;
-- ALTER TABLE genre ADD UNIQUE KEY uq_genre_type_name (content_type, genre_name);
