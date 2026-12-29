package MainApp.model;

/** A reusable normalized tag and its category for one content type. */
public record ContentTag(int tagId, String contentType, String tagName, String tagCategory) {
}
