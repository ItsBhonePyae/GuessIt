package local_test_files.Admin_Test.model;

/** Counters shown on the dashboard, all read live from the database. */
public record DashboardStats(int totalUsers, int activeUsers, int admins, int assets,
                             int activeAssets, int movies, int songs, int matches,
                             int pendingReports, int failedLogins) {
}
