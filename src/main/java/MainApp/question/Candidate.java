package MainApp.question;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One live provider candidate or correct-answer record used by the question
 * pipeline. Feature values come only from live provider responses; missing
 * data stays absent instead of being invented.
 */
public record Candidate(String provider, String externalId, String title,
                        String subtitle, Map<String, Object> features) {

    public Candidate {
        provider = provider == null ? "" : provider.trim();
        externalId = externalId == null ? "" : externalId.trim();
        title = title == null ? "" : title.trim();
        subtitle = subtitle == null ? "" : subtitle.trim();
        features = features == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(features));
    }

    public Object feature(String key) {
        Object value = features.get(key);
        return value == null ? "" : value;
    }

    public String featureText(String key) {
        Object value = features.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    public int featureInt(String key) {
        Object value = features.get(key);
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(featureText(key));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public long featureLong(String key) {
        Object value = features.get(key);
        if (value instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(featureText(key));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    public boolean featureBoolean(String key) {
        Object value = features.get(key);
        if (value instanceof Boolean b) {
            return b;
        }
        return "true".equalsIgnoreCase(featureText(key));
    }

    @SuppressWarnings("unchecked")
    public Iterable<String> featureList(String key) {
        Object value = features.get(key);
        if (value instanceof Iterable<?> iterable) {
            return (Iterable<String>) iterable;
        }
        return java.util.List.of();
    }
}
