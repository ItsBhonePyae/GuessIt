package MainApp.admin.model;

/** One user_report row joined with the reporter, asset and resolver names. */
public record ReportRow(int id, Integer userId, String reporter, String reporterEmail,
                        Integer contentId, String contentTitle, Integer sceneId,
                        String reportType, String message, String status,
                        String createdAt, String resolvedAt, String resolvedBy,
                        String avatarFile) {
}
