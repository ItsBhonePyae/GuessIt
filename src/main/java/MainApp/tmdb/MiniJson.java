package MainApp.tmdb;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small JSON reader for the TMDB responses: objects become {@code Map<String,
 * Object>}, arrays become {@code List<Object>}, numbers become {@code Double}.
 * The project ships no JSON library, and TMDB answers are plain JSON.
 */
public final class MiniJson {

    private final String text;
    private int index;

    private MiniJson(String text) {
        this.text = text;
    }

    public static Object parse(String json) {
        MiniJson reader = new MiniJson(json == null ? "" : json);
        reader.skipSpace();
        Object value = reader.value();
        reader.skipSpace();
        return value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(String json) {
        Object value = parse(json);
        return value instanceof Map ? (Map<String, Object>) value : Map.of();
    }

    private Object value() {
        if (index >= text.length()) {
            return null;
        }
        char c = text.charAt(index);
        return switch (c) {
            case '{' -> objectValue();
            case '[' -> arrayValue();
            case '"' -> stringValue();
            case 't' -> literal("true", Boolean.TRUE);
            case 'f' -> literal("false", Boolean.FALSE);
            case 'n' -> literal("null", null);
            default -> numberValue();
        };
    }

    private Map<String, Object> objectValue() {
        Map<String, Object> map = new LinkedHashMap<>();
        index++; // {
        skipSpace();
        if (peek() == '}') {
            index++;
            return map;
        }
        while (index < text.length()) {
            skipSpace();
            String key = stringValue();
            skipSpace();
            if (peek() == ':') {
                index++;
            }
            skipSpace();
            map.put(key, value());
            skipSpace();
            char c = peek();
            index++;
            if (c == '}') {
                break;
            }
        }
        return map;
    }

    private List<Object> arrayValue() {
        List<Object> list = new ArrayList<>();
        index++; // [
        skipSpace();
        if (peek() == ']') {
            index++;
            return list;
        }
        while (index < text.length()) {
            skipSpace();
            list.add(value());
            skipSpace();
            char c = peek();
            index++;
            if (c == ']') {
                break;
            }
        }
        return list;
    }

    private String stringValue() {
        StringBuilder out = new StringBuilder();
        if (peek() != '"') {
            return out.toString();
        }
        index++;
        while (index < text.length()) {
            char c = text.charAt(index++);
            if (c == '"') {
                break;
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (index >= text.length()) {
                break;
            }
            char escape = text.charAt(index++);
            switch (escape) {
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'u' -> {
                    if (index + 4 <= text.length()) {
                        out.append((char) Integer.parseInt(text.substring(index, index + 4), 16));
                        index += 4;
                    }
                }
                default -> out.append(escape);
            }
        }
        return out.toString();
    }

    private Object numberValue() {
        int start = index;
        while (index < text.length()) {
            char c = text.charAt(index);
            if (c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E'
                    || (c >= '0' && c <= '9')) {
                index++;
            } else {
                break;
            }
        }
        try {
            return Double.parseDouble(text.substring(start, index));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Object literal(String word, Object value) {
        if (text.startsWith(word, index)) {
            index += word.length();
            return value;
        }
        index++;
        return null;
    }

    private char peek() {
        return index < text.length() ? text.charAt(index) : '\0';
    }

    private void skipSpace() {
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
    }
}
