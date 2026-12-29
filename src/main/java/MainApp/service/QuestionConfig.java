package MainApp.service;

import MainApp.util.EnvConfig;

/** Settings used by the live question search pipeline. */
public final class QuestionConfig {

    private QuestionConfig() {
    }

    public static String domesticLanguage() {
        return setting("guessit.domestic.language", "DOMESTIC_LANGUAGE", "my");
    }

    public static String domesticCountry() {
        return setting("guessit.domestic.country", "DOMESTIC_COUNTRY", "MM");
    }

    public static String wikidataContactEmail() {
        String explicit = setting("guessit.wikidata.email", "GUESSIT_WIKIDATA_EMAIL", "");
        if (!explicit.isBlank()) {
            return explicit;
        }
        String mail = setting("guessit.wikidata.email", "GUESSIT_MAIL_EMAIL", "");
        if (!mail.isBlank()) {
            return mail;
        }
        return "guessit@example.com";
    }

    public static String itunesCountry() {
        return setting("guessit.itunes.country", "ITUNES_COUNTRY", "US");
    }

    private static String setting(String propertyKey, String environmentKey, String fallback) {
        String value = System.getProperty(propertyKey);
        if (!EnvConfig.present(value)) {
            value = EnvConfig.os(environmentKey);
        }
        if (!EnvConfig.present(value)) {
            value = EnvConfig.dotenv(environmentKey);
        }
        return EnvConfig.present(value) ? value.trim() : fallback;
    }
}
