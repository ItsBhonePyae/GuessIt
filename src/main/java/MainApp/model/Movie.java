package MainApp.model;

/** A playable content row from content + its first scene path. */
public record Movie(int id, String title, String type, String category,
                    String scenePath, double duration) {
}
