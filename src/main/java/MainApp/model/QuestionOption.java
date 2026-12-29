package MainApp.model;

/**
 * One public answer option. The client only receives the option position,
 * title and subtitle; it never receives provider identifiers or a correct flag.
 */
public record QuestionOption(int position, String title, String subtitle) {

    public QuestionOption {
        subtitle = subtitle == null ? "" : subtitle;
    }

    public QuestionOption(int position, String title) {
        this(position, title, "");
    }
}
