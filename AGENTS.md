# AGENTS.md — GuessIt (JavaGroupProject)

This is a JavaFX desktop application built with Maven in IntelliJ IDEA, using
SceneBuilder for FXML UI design and MySQL for the database.

## Tech stack

- **Java 16+** (run with a full JDK, e.g. `C:\Users\Lenovo\.jdks\liberica-full-26.0.2.1`
  — the IntelliJ-bundled JBR is missing `jdk.jsobject` and cannot run `javafx.web`)
- **JavaFX 21** via the `javafx-maven-plugin` — run with `mvnw javafx:run`
- **Maven** (`mvnw` / `mvnw.cmd` wrapper, no local install needed)
- **MySQL** via `com.mysql:mysql-connector-j`
- **jBCrypt** (`org.mindrot:jbcrypt`) for secure password hashing
- SceneBuilder for editing `.fxml` files

## Project structure

```
GuessIt/
├── AGENTS.md                      <- this file
├── .env / .env.example            <- local secrets (gitignored) + template
├── pom.xml                        <- Maven config + dependencies
├── mvnw / mvnw.cmd                <- Maven wrapper
└── src/
    ├── main/
    │   ├── java/
    │   │   ├── module-info.java
    │   │   └── MainApp/           <- entire application code
    │   │       ├── Main.java      <- JavaFX entry point
    │   │       ├── app/           <- Application subclass
    │   │       ├── admin/         <- admin console controllers/DAOs/models
    │   │       ├── controller/    <- game/auth/player controllers
    │   │       ├── dao/           <- database access
    │   │       ├── genius/        <- Genius song search
    │   │       ├── model/         <- plain data records
    │   │       ├── tmdb/          <- TMDB movie search/posters
    │   │       ├── util/          <- helpers, EnvConfig, DBUtil, Navigator
    │   │       └── view/          <- FXML views and CSS (copied to /fxml/MainApp)
    │   └── resources/
    │       └── assets/            <- bundled images, posters, video clips
    └── test/java/MainApp/         <- unit tests
```

Only main code is under `MainApp`; legacy demo/test trees were removed.

## Rules

1. **MainApp `.fxml` and `.css` files live in `src/main/java/MainApp/view`** —
   Maven copies them to `/fxml/MainApp` at build time. Other resources live in
   `src/main/resources`.
2. **Controllers never run SQL.** A Controller calls a DAO; the DAO uses
   `DBUtil` for its `Connection`.
3. **Passwords are never stored in plain text.** Hash with jBCrypt
   (`BCrypt.hashpw(...)`) on register, check with `BCrypt.checkpw(...)` on login.
4. **FXML Controller packages must be opened** in `module-info.java`, e.g.
   `opens MainApp.controller to javafx.fxml;`.
5. Models are plain POJOs — no JavaFX imports, no JDBC imports.

## Key dependencies (pom.xml)

| Dependency | Purpose |
|---|---|
| `com.mysql:mysql-connector-j:9.3.0` | MySQL JDBC driver |
| `org.mindrot:jbcrypt:0.4` | secure password hashing |
| `org.openjfx:javafx-*:21.0.6` | UI toolkit |
| `uk.co.caprica.vlcj` / `vlcj-javafx` | embedded video playback (game clips) |
| AtlantaFX, AnimateFX, Ikonli, ControlsFX | theming / animation / icons |

## Running

```bash
# terminal (JAVA_HOME must point to a full JDK)
.\mvnw.cmd javafx:run
```

or in IntelliJ: Maven panel → `JavaGroupProject` → Plugins → `javafx` → `javafx:run`.

## TMDB integration

- Secrets/credentials live in the project-root `.env` (gitignored, loaded by
  `MainApp.util.EnvConfig`); see `.env.example` for the supported keys:
  `DB_URL`, `DB_USER`, `DB_PASSWORD`, `TMDB_API_KEY`, `GENIUS_API_KEY`,
  `GUESSIT_MAIL_*`, `GUESSIT_GOOGLE_CLIENT_*`, plus `LEGACY_DB_*`.
- API keys/DB password: `.env` (`TMDB_API_KEY`, `GENIUS_API_KEY`,
  `DB_PASSWORD`), or real env vars / JVM flags, which win over `.env`.
  Legacy `.properties` config files were removed.
- Code: `src/main/java/MainApp/tmdb` — `TmdbClient` (search, details,
  poster bytes, on-disk cache in `~/.guessit/tmdb-cache`), `MiniJson`,
  `TmdbImages` (background artwork for the UI), `PosterStore` (downloads into
  `src/main/resources/assets/TMDB movie posters`), `TmdbEnrichment` (poster
  backfill for assets added before this feature).
- Posters are fetched from `image.tmdb.org`; when that host is unreachable
  (many networks reset it) the client probes once and falls back to the public
  `wsrv.nl` image proxy. Downloaded files are mirrored into `target/classes`, and
  the project folder is found from the running classes, not the working dir.
- The Assets page downloads missing posters automatically, and the
  `Fetch posters` button retries on demand.
- `content` gained four nullable columns, added automatically on first use by
  `MainApp.admin.dao.ContentSchema`: `poster_file`, `tmdb_id`,
  `release_year`, `overview`.

## Genius integration

- Song search in the Add Asset dialog uses the Genius API.
- Token: `GENIUS_API_KEY` in `.env`, or the `GENIUS_API_KEY` / `GENIUS_ACCESS_TOKEN` env var
  / `-Dgenius.apiKey=...`, which win over `.env`.
- Code: `src/main/java/MainApp/genius` — `GeniusConfig` (credentials),
  `GeniusClient` (Bearer-auth `/search`), `GeniusSong` (result model).
- Genius does not provide a music genre, so `MainApp.util.SongGenreLookup`
  enriches a picked song from the public no-key iTunes Search catalog
  (`primaryGenreName`), falling back to `Music` if unavailable.
- Picking a song fills the title, genre tag, artist, album, release date and
  artwork automatically.
