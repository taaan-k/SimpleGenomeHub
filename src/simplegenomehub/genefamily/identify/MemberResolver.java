package simplegenomehub.genefamily.identify;

import simplegenomehub.genefamily.FamilyAnnotationIndex;
import simplegenomehub.genefamily.model.FamilyCandidate;

import java.util.ArrayList;
import java.util.List;

/**
 * Crosses the boundary between a protein hit and the annotation.
 *
 * <p>A search reports protein identifiers; a gene set stores transcript identifiers together
 * with the gene's coordinates. This step replaces each hit identifier with the canonical
 * transcript identifier, attaches the gene, and fills in the location. Identifiers that the
 * annotation does not know are kept — dropping them silently would hide a genome/annotation
 * mismatch — but they are counted and reported.</p>
 */
public final class MemberResolver {

    /** What happened while mapping identifiers. */
    public static final class Resolution {
        private int resolved;
        private int unresolved;
        private int withoutLocation;
        private final List<String> unresolvedIds = new ArrayList<>();
        private final List<String> notes = new ArrayList<>();

        public int getResolved() {
            return resolved;
        }

        public int getUnresolved() {
            return unresolved;
        }

        public int getWithoutLocation() {
            return withoutLocation;
        }

        public List<String> getUnresolvedIds() {
            return unresolvedIds;
        }

        public List<String> getNotes() {
            return notes;
        }

        /** One-line summary for the status bar. */
        public String summary() {
            StringBuilder builder = new StringBuilder();
            builder.append(resolved).append(" mapped");
            if (unresolved > 0) {
                builder.append(", ").append(unresolved).append(" not in the annotation");
            }
            if (withoutLocation > 0) {
                builder.append(", ").append(withoutLocation).append(" without coordinates");
            }
            return builder.toString();
        }
    }

    private MemberResolver() {
    }

    public static Resolution annotate(List<FamilyCandidate> candidates, FamilyAnnotationIndex index) {
        Resolution resolution = new Resolution();
        if (candidates == null || candidates.isEmpty()) {
            return resolution;
        }
        if (index == null || index.isEmpty()) {
            resolution.notes.add("The annotation exposes no transcript-to-gene links; "
                + "identifiers were kept as reported by the search.");
            for (FamilyCandidate candidate : candidates) {
                applyLocation(candidate, index, resolution);
            }
            return resolution;
        }

        for (FamilyCandidate candidate : candidates) {
            String hitId = candidate.getTranscriptId();
            String canonical = index.canonicalTranscript(hitId);
            if (canonical == null) {
                resolution.unresolved++;
                if (resolution.unresolvedIds.size() < 20) {
                    resolution.unresolvedIds.add(hitId);
                }
                candidate.setNote("Not found in the annotation");
                applyLocation(candidate, index, resolution);
                continue;
            }
            resolution.resolved++;
            candidate.setTranscriptId(canonical);
            candidate.setGeneId(index.geneForTranscript(canonical));
            applyLocation(candidate, index, resolution);
        }

        if (resolution.unresolved > 0) {
            resolution.notes.add(resolution.unresolved + " identifier(s) were not present in the "
                + "annotation. They are shown in the table but have no gene or position; "
                + "the first ones are: " + String.join(", ", resolution.unresolvedIds));
        }
        return resolution;
    }

    private static void applyLocation(FamilyCandidate candidate, FamilyAnnotationIndex index,
                                      Resolution resolution) {
        if (index == null) {
            resolution.withoutLocation++;
            return;
        }
        FamilyAnnotationIndex.Location location = index.locationFor(
            candidate.getGeneId().isEmpty() ? candidate.getTranscriptId() : candidate.getGeneId());
        if (location == null || !location.isValid()) {
            resolution.withoutLocation++;
            return;
        }
        candidate.setChromosome(location.getChromosome());
        candidate.setStart(location.getStart());
        candidate.setEnd(location.getEnd());
    }
}
