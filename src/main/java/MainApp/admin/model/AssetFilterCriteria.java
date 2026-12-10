package MainApp.admin.model;

import java.time.LocalDate;

/** Search, type, status, and creation-date filters for admin assets. */
public record AssetFilterCriteria(String search, String type, String status,
                                  LocalDate createdFrom, LocalDate createdTo) {
    public static AssetFilterCriteria empty() {
        return new AssetFilterCriteria("", "All types", "Any status", null, null);
    }
}
