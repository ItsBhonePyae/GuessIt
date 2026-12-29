package MainApp.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Encodes and decodes the stored-option order presented to a player. A round
 * stores the displayed order as a comma-separated permutation of the stored
 * option positions (for example {@code 4,1,6,2,5,3}), so the backend can both
 * display shuffled titles and validate the selected position authoritatively.
 */
public final class OptionOrder {

    private OptionOrder() {
    }

    /** Encodes displayed stored positions as {@code 1,2,3,...}. */
    public static String encode(List<Integer> storedPositions) {
        if (storedPositions == null || storedPositions.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (Integer position : storedPositions) {
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(position == null ? 0 : position);
        }
        return out.toString();
    }

    /** Parses an order, returning {@code null} when it is missing or invalid. */
    public static List<Integer> parse(String order, int optionCount) {
        if (order == null || order.isBlank() || optionCount <= 0) {
            return null;
        }
        String[] parts = order.trim().split(",");
        if (parts.length != optionCount) {
            return null;
        }
        List<Integer> positions = new ArrayList<>(optionCount);
        boolean[] seen = new boolean[optionCount + 1];
        for (String part : parts) {
            int value;
            try {
                value = Integer.parseInt(part.trim());
            } catch (NumberFormatException e) {
                return null;
            }
            if (value < 1 || value > optionCount || seen[value]) {
                return null;
            }
            seen[value] = true;
            positions.add(value);
        }
        return positions;
    }

    /**
     * Maps a displayed 1-based position to the stored option position. Falls
     * back to the displayed position when no valid order is stored.
     */
    public static int storedPosition(String order, int displayedPosition, int optionCount) {
        if (displayedPosition < 1 || displayedPosition > optionCount) {
            return -1;
        }
        List<Integer> parsed = parse(order, optionCount);
        if (parsed == null) {
            return displayedPosition;
        }
        return parsed.get(displayedPosition - 1);
    }
}
