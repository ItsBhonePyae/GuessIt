package local_test_files.Admin_Test.model;

/** One content row with its first hint and aggregated scene info. */
public record AssetRow(int id, String type, String title, String category, String hint,
                       String difficulty, String duration, String status, String createdAt) {
}
