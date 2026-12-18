package MainApp.dao;

import java.time.LocalDateTime;

/**
 * One row of the asset dashboard table. Built from the {@code content},
 * {@code scene} and {@code hint} tables; it is not a database table itself.
 */
public record AssetRow(
        int contentId,
        String type,
        String title,
        String category,
        String hint,
        String difficulty,
        String duration,
        String status,
        boolean active,
        LocalDateTime createdAt) {
}
