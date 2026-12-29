package MainApp.question;

import MainApp.util.Normalization;
import MainApp.wikidata.WikidataClient;
import MainApp.wikidata.WikidataPerson;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live Wikidata celebrity provider (guide section 4.3): correct answer
 * properties are fetched live, peers share occupation/citizenship/birth era
 * and keep the same gender so a photo clue does not reveal the answer.
 */
public final class CelebrityCandidateProvider implements CandidateProvider {

    public static final String PROVIDER = FeatureKeys.PROVIDER_WIKIDATA;

    @Override
    public String providerKey() {
        return PROVIDER;
    }

    @Override
    public Candidate fetchAnswer(String externalId) throws ProviderException {
        String qid = externalId == null ? "" : externalId.trim();
        if (!qid.matches("(?i)Q\\d+")) {
            throw ProviderErrors.notFound(PROVIDER, "Invalid Wikidata item id.");
        }
        try {
            WikidataPerson person = WikidataClient.personDetailsLive(qid);
            if (person.label() == null || person.label().isBlank()
                    || Normalization.isWikidataId(person.label())) {
                throw ProviderErrors.notFound(PROVIDER,
                        "Wikidata person has no English label.");
            }
            return toCandidate(person.id(), person.label(), person.description(),
                    person.birthDate(), person.sitelinks(), person.occupationIds(),
                    person.citizenshipIds(), person.genderId());
        } catch (IOException e) {
            throw ProviderErrors.translate(PROVIDER, e);
        }
    }

    @Override
    public List<Candidate> searchLive(Candidate answer, int widen, String category)
            throws ProviderException {
        if (answer == null) {
            return List.of();
        }
        List<String> occupations = strings(answer, FeatureKeys.OCCUPATION_IDS);
        List<String> citizenship = strings(answer, FeatureKeys.CITIZENSHIP_IDS);
        int birthYear = answer.featureInt(FeatureKeys.YEAR);
        int window = widen <= 0 ? 10 : 20;
        String cat = category == null ? "" : category.trim().toLowerCase(java.util.Locale.ROOT);
        boolean relaxCitizenship = !"domestic".equals(cat);
        try {
            List<WikidataClient.CelebrityPeer> peers = WikidataClient.celebrityPeers(
                    occupations, citizenship, answer.featureText(FeatureKeys.GENDER),
                    birthYear, window, relaxCitizenship, answer.externalId());
            return usableCandidates(peers);
        } catch (IOException e) {
            throw ProviderErrors.translate(PROVIDER, e);
        }
    }

    /**
     * Converts SPARQL peers into candidate options. Wikidata's label service
     * returns the raw item id ("Q1450") when an item has no label in the
     * requested languages; such a peer is dropped instead of being offered as
     * an option title.
     */
    static List<Candidate> usableCandidates(List<WikidataClient.CelebrityPeer> peers) {
        List<Candidate> out = new ArrayList<>();
        if (peers == null) {
            return out;
        }
        for (WikidataClient.CelebrityPeer peer : peers) {
            if (peer == null || peer.qid() == null || peer.qid().isBlank()
                    || peer.label() == null || peer.label().isBlank()
                    || Normalization.isWikidataId(peer.label())
                    || peer.label().trim().equalsIgnoreCase(peer.qid().trim())) {
                continue;
            }
            out.add(toCandidate(peer.qid(), peer.label(), "",
                    peer.birthYear() > 0 ? String.valueOf(peer.birthYear()) : "",
                    peer.sitelinks(), peer.occupationIds(), peer.citizenshipIds(),
                    peer.genderId()));
        }
        return out;
    }

    private static Candidate toCandidate(String qid, String label, String description,
                                         String birthDate, int sitelinks,
                                         List<String> occupationIds,
                                         List<String> citizenshipIds, String genderId) {
        Integer year = Normalization.parseYear(birthDate);
        Map<String, Object> features = new LinkedHashMap<>();
        features.put(FeatureKeys.OCCUPATION_IDS, occupationIds == null
                ? List.of() : List.copyOf(occupationIds));
        features.put(FeatureKeys.CITIZENSHIP_IDS, citizenshipIds == null
                ? List.of() : List.copyOf(citizenshipIds));
        if (genderId != null && !genderId.isBlank()) {
            features.put(FeatureKeys.GENDER, genderId.trim());
        }
        if (year != null && year > 0) {
            features.put(FeatureKeys.YEAR, year);
        }
        features.put(FeatureKeys.SITELINKS, sitelinks);
        if (description != null && !description.isBlank()) {
            features.put(FeatureKeys.DESCRIPTION, description.trim());
        }
        features.put(FeatureKeys.LABEL, label == null ? "" : label.trim());
        String subtitle = description == null ? "" : description.trim();
        if (subtitle.isBlank() && year != null && year > 0) {
            subtitle = String.valueOf(year);
        }
        return new Candidate(PROVIDER, qid.trim(), label == null ? "" : label.trim(),
                subtitle, features);
    }

    private static List<String> strings(Candidate candidate, String key) {
        List<String> out = new ArrayList<>();
        for (String value : candidate.featureList(key)) {
            if (value != null && !value.isBlank() && !out.contains(value.trim())) {
                out.add(value.trim());
            }
        }
        return out;
    }
}
