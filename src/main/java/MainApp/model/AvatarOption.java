package MainApp.model;

/** One selectable avatar row of the avatar table. */
public record AvatarOption(int id, String name, String file) {

    /** True when the file lives in the app resources instead of the user folder. */
    public boolean bundled() {
        return file != null && file.startsWith("/");
    }
}
