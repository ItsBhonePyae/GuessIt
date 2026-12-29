package MainApp.wikidata;

import java.util.List;

/**
 * Structured person metadata resolved from a Wikidata entity. Untyped values
 * stay empty; missing properties are never invented.
 */
public record WikidataPerson(
        String id,
        String label,
        String description,
        List<String> occupations,
        List<String> countriesOfCitizenship,
        String genderId,
        String birthDate,
        List<String> birthPlaces,
        List<String> notableWorks,
        List<String> awards,
        List<String> educatedAt,
        int sitelinks,
        String posterFile,
        List<String> occupationIds,
        List<String> citizenshipIds) {

    public WikidataPerson {
        occupations = occupations == null ? List.of() : List.copyOf(occupations);
        countriesOfCitizenship = countriesOfCitizenship == null
                ? List.of() : List.copyOf(countriesOfCitizenship);
        birthPlaces = birthPlaces == null ? List.of() : List.copyOf(birthPlaces);
        notableWorks = notableWorks == null ? List.of() : List.copyOf(notableWorks);
        awards = awards == null ? List.of() : List.copyOf(awards);
        educatedAt = educatedAt == null ? List.of() : List.copyOf(educatedAt);
        genderId = genderId == null ? "" : genderId;
        occupationIds = occupationIds == null ? List.of() : List.copyOf(occupationIds);
        citizenshipIds = citizenshipIds == null ? List.of() : List.copyOf(citizenshipIds);
    }

    /** Backwards-compatible constructor without structured claim ids. */
    public WikidataPerson(String id, String label, String description,
                          List<String> occupations, List<String> countriesOfCitizenship,
                          String genderId, String birthDate, List<String> birthPlaces,
                          List<String> notableWorks, List<String> awards,
                          List<String> educatedAt, int sitelinks, String posterFile) {
        this(id, label, description, occupations, countriesOfCitizenship, genderId,
                birthDate, birthPlaces, notableWorks, awards, educatedAt, sitelinks,
                posterFile, List.of(), List.of());
    }

    /** Backwards-compatible constructor for callers without gender/sitelinks. */
    public WikidataPerson(String id, String label, String description,
                          List<String> occupations, List<String> countriesOfCitizenship,
                          String birthDate, List<String> birthPlaces,
                          List<String> notableWorks, List<String> awards,
                          List<String> educatedAt, String posterFile) {
        this(id, label, description, occupations, countriesOfCitizenship, "",
                birthDate, birthPlaces, notableWorks, awards, educatedAt, 0, posterFile,
                List.of(), List.of());
    }

    public boolean hasPoster() {
        return posterFile != null && !posterFile.isBlank();
    }
}
