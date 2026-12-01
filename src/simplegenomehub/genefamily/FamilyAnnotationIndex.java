package simplegenomehub.genefamily;

import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.SequenceExtractor;
import simplegenomehub.util.fileio.SequenceIdNormalizer;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A small index over one annotation file: which gene a transcript belongs to, and where the
 * gene sits.
 *
 * <p>Search hits name proteins, but a gene set is keyed on transcript identifiers and stores
 * the gene's location, so the identification step has to cross that boundary. The existing
 * annotation loader is reused instead of writing a third GFF parser; this class only keeps
 * the two maps the module actually needs and drops the feature list afterwards.</p>
 */
public final class FamilyAnnotationIndex {

    private static final Logger logger = Logger.getLogger(FamilyAnnotationIndex.class.getName());

    /** Half-open-free genome interval, 1-based inclusive like GFF3 and gene sets. */
    public static final class Location {
        private final String chromosome;
        private final long start;
        private final long end;
        private final String strand;

        Location(String chromosome, long start, long end, String strand) {
            this.chromosome = chromosome == null ? "" : chromosome;
            this.start = Math.min(start, end);
            this.end = Math.max(start, end);
            this.strand = strand == null ? "." : strand;
        }

        public String getChromosome() {
            return chromosome;
        }

        public long getStart() {
            return start;
        }

        public long getEnd() {
            return end;
        }

        public String getStrand() {
            return strand;
        }

        public boolean isValid() {
            return !chromosome.isEmpty() && start >= 1 && end >= start;
        }
    }

    private final Map<String, String> geneByTranscript = new LinkedHashMap<>();
    private final Map<String, List<String>> transcriptsByGene = new LinkedHashMap<>();
    private final Map<String, Location> geneLocations = new LinkedHashMap<>();
    private final Map<String, Location> transcriptLocations = new LinkedHashMap<>();
    private final Map<String, String> canonicalTranscriptByAlias = new LinkedHashMap<>();

    private FamilyAnnotationIndex() {
    }

    /** Builds the index from the genome's annotation file. */
    public static FamilyAnnotationIndex load(SpeciesInfo species) throws IOException {
        File annotationFile = species == null ? null : species.getAnnotationFile();
        if (annotationFile == null || !annotationFile.isFile()) {
            throw new IOException("The selected genome has no annotation file, so hits cannot be "
                + "mapped to genes. Import a GFF3/GTF annotation first.");
        }
        Map<String, List<SequenceExtractor.FeatureInfo>> featuresByType =
            SequenceExtractor.parseAnnotationFile(annotationFile);
        FamilyAnnotationIndex index = new FamilyAnnotationIndex();
        index.collectGenes(featuresByType);
        index.collectTranscripts(featuresByType);
        index.backfillMissingGeneLocations();
        index.buildAliasIndex();
        logger.info("Gene family index: " + index.geneLocations.size() + " genes, "
            + index.geneByTranscript.size() + " transcripts");
        return index;
    }

    /** Genes declared in the file, with their own coordinates. */
    private void collectGenes(Map<String, List<SequenceExtractor.FeatureInfo>> featuresByType) {
        for (String type : new String[]{"gene", "pseudogene"}) {
            List<SequenceExtractor.FeatureInfo> features = featuresFor(featuresByType, type);
            if (features == null) {
                continue;
            }
            for (SequenceExtractor.FeatureInfo feature : features) {
                String geneId = pickGeneId(feature);
                if (geneId.isEmpty()) {
                    continue;
                }
                geneLocations.putIfAbsent(geneId,
                    new Location(feature.getSeqId(), feature.getStart(), feature.getEnd(),
                        feature.getStrand()));
            }
        }
    }

    /** Transcript features supply the gene linkage; CDS/exon are used as a last resort. */
    private void collectTranscripts(Map<String, List<SequenceExtractor.FeatureInfo>> featuresByType) {
        for (String type : new String[]{"mRNA", "transcript", "rna"}) {
            List<SequenceExtractor.FeatureInfo> features = featuresFor(featuresByType, type);
            if (features == null) {
                continue;
            }
            for (SequenceExtractor.FeatureInfo feature : features) {
                registerTranscript(feature);
            }
        }
        // GTF often has no mRNA rows separate from the exons but still carries both ids.
        for (String type : new String[]{"exon", "CDS"}) {
            List<SequenceExtractor.FeatureInfo> features = featuresFor(featuresByType, type);
            if (features == null) {
                continue;
            }
            for (SequenceExtractor.FeatureInfo feature : features) {
                registerTranscript(feature);
            }
        }
    }

    private void registerTranscript(SequenceExtractor.FeatureInfo feature) {
        String transcriptId = pickTranscriptId(feature);
        if (transcriptId.isEmpty()) {
            return;
        }
        String geneId = pickParentGeneId(feature, transcriptId);
        geneByTranscript.putIfAbsent(transcriptId, geneId);
        List<String> transcripts = transcriptsByGene.get(geneId);
        if (transcripts == null) {
            transcripts = new ArrayList<>();
            transcriptsByGene.put(geneId, transcripts);
        }
        if (!transcripts.contains(transcriptId)) {
            transcripts.add(transcriptId);
        }
        Location location = new Location(feature.getSeqId(), feature.getStart(), feature.getEnd(),
            feature.getStrand());
        if (location.isValid()) {
            Location existing = transcriptLocations.get(transcriptId);
            if (existing == null) {
                transcriptLocations.put(transcriptId, location);
            } else {
                transcriptLocations.put(transcriptId, new Location(existing.getChromosome(),
                    Math.min(existing.getStart(), location.getStart()),
                    Math.max(existing.getEnd(), location.getEnd()), existing.getStrand()));
            }
        }
    }

    /** Genes with transcripts but no {@code gene} row still need a location. */
    private void backfillMissingGeneLocations() {
        for (Map.Entry<String, List<String>> entry : transcriptsByGene.entrySet()) {
            String geneId = entry.getKey();
            if (geneLocations.containsKey(geneId)) {
                continue;
            }
            Location merged = null;
            for (String transcriptId : entry.getValue()) {
                Location location = transcriptLocations.get(transcriptId);
                if (location == null || !location.isValid()) {
                    continue;
                }
                if (merged == null) {
                    merged = location;
                } else if (merged.getChromosome().equals(location.getChromosome())) {
                    merged = new Location(merged.getChromosome(),
                        Math.min(merged.getStart(), location.getStart()),
                        Math.max(merged.getEnd(), location.getEnd()), merged.getStrand());
                }
            }
            if (merged != null && merged.isValid()) {
                geneLocations.put(geneId, merged);
            }
        }
    }

    private void buildAliasIndex() {
        for (String transcriptId : geneByTranscript.keySet()) {
            String alias = SequenceIdNormalizer.stripCommonSuffix(transcriptId);
            canonicalTranscriptByAlias.putIfAbsent(alias, transcriptId);
            canonicalTranscriptByAlias.putIfAbsent(transcriptId, transcriptId);
        }
    }

    /** Canonical transcript id for a hit id, or {@code null} when nothing matches. */
    public String canonicalTranscript(String id) {
        if (SequenceIdNormalizer.isBlank(id)) {
            return null;
        }
        String trimmed = id.trim();
        String direct = canonicalTranscriptByAlias.get(trimmed);
        if (direct != null) {
            return direct;
        }
        String stripped = SequenceIdNormalizer.stripGffNamespace(trimmed);
        if (!stripped.equals(trimmed)) {
            String strippedHit = canonicalTranscriptByAlias.get(stripped);
            if (strippedHit != null) {
                return strippedHit;
            }
        }
        String normalized = SequenceIdNormalizer.stripCommonSuffix(stripped);
        String transcript = canonicalTranscriptByAlias.get(normalized);
        if (transcript != null) {
            return transcript;
        }
        // Many annotations name the protein after the gene (one transcript per gene). Accept such
        // an identifier too and answer with the gene's first transcript, otherwise every hit would
        // be reported as "not in the annotation" despite being perfectly resolvable.
        String geneId = canonicalGeneId(normalized);
        if (geneId != null) {
            List<String> geneTranscripts = transcriptsByGene.get(geneId);
            if (geneTranscripts != null && !geneTranscripts.isEmpty()) {
                return geneTranscripts.get(0);
            }
        }
        return null;
    }

    /** Canonical gene id when the identifier names a gene rather than a transcript. */
    private String canonicalGeneId(String id) {
        if (SequenceIdNormalizer.isBlank(id)) {
            return null;
        }
        String trimmed = id.trim();
        if (geneLocations.containsKey(trimmed)) {
            return trimmed;
        }
        String stripped = SequenceIdNormalizer.stripGffNamespace(trimmed);
        if (!stripped.equals(trimmed) && geneLocations.containsKey(stripped)) {
            return stripped;
        }
        return null;
    }

    /** Gene a transcript belongs to; falls back to the transcript itself for gene-less files. */
    public String geneForTranscript(String transcriptId) {
        if (transcriptId == null) {
            return "";
        }
        String geneId = geneByTranscript.get(transcriptId);
        if (geneId != null && !geneId.isEmpty()) {
            return geneId;
        }
        String canonical = canonicalTranscript(transcriptId);
        if (canonical != null) {
            geneId = geneByTranscript.get(canonical);
            if (geneId != null && !geneId.isEmpty()) {
                return geneId;
            }
        }
        // Some annotations name the transcript after the gene.
        return transcriptId;
    }

    /** Location of a gene, or of the transcript when the gene row is missing. */
    public Location locationFor(String idOrGene) {
        if (SequenceIdNormalizer.isBlank(idOrGene)) {
            return null;
        }
        String id = idOrGene.trim();
        Location location = geneLocations.get(id);
        if (location != null) {
            return location;
        }
        String canonical = canonicalTranscript(id);
        if (canonical != null) {
            String geneId = geneByTranscript.get(canonical);
            if (geneId != null) {
                location = geneLocations.get(geneId);
                if (location != null) {
                    return location;
                }
            }
            return transcriptLocations.get(canonical);
        }
        return transcriptLocations.get(id);
    }

    public List<String> transcriptsForGene(String geneId) {
        List<String> transcripts = transcriptsByGene.get(geneId);
        return transcripts == null ? new ArrayList<>() : new ArrayList<>(transcripts);
    }

    public boolean isEmpty() {
        return geneByTranscript.isEmpty();
    }

    public int getGeneCount() {
        return geneLocations.size();
    }

    public int getTranscriptCount() {
        return geneByTranscript.size();
    }

    // --------------------------------------------------------------- helpers

    private static List<SequenceExtractor.FeatureInfo> featuresFor(
        Map<String, List<SequenceExtractor.FeatureInfo>> featuresByType, String type) {
        if (featuresByType == null || type == null) {
            return null;
        }
        List<SequenceExtractor.FeatureInfo> direct = featuresByType.get(type);
        if (direct != null) {
            return direct;
        }
        String wanted = type.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, List<SequenceExtractor.FeatureInfo>> entry : featuresByType.entrySet()) {
            if (entry.getKey() != null && entry.getKey().toLowerCase(Locale.ROOT).equals(wanted)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String pickGeneId(SequenceExtractor.FeatureInfo feature) {
        String id = firstNonEmpty(feature.getGeneId(),
            feature.getAttribute("ID"),
            feature.getAttribute("gene_id"),
            feature.getAttribute("Name"));
        return SequenceIdNormalizer.stripGffNamespace(id);
    }

    private static String pickTranscriptId(SequenceExtractor.FeatureInfo feature) {
        String id = firstNonEmpty(feature.getTranscriptId(),
            feature.getAttribute("ID"),
            feature.getAttribute("transcript_id"));
        return SequenceIdNormalizer.stripGffNamespace(id);
    }

    private static String pickParentGeneId(SequenceExtractor.FeatureInfo feature,
                                           String fallbackTranscriptId) {
        String parent = firstNonEmpty(
            feature.getGeneId(),
            feature.getAttribute("Parent"),
            feature.getAttribute("gene_id"),
            feature.getAttribute("gene"));
        if (parent.isEmpty()) {
            return fallbackTranscriptId;
        }
        int comma = parent.indexOf(',');
        if (comma > 0) {
            parent = parent.substring(0, comma);
        }
        // GFF3 rows may store a transcript as the parent of an exon; keep only gene-looking parents.
        String stripped = SequenceIdNormalizer.stripGffNamespace(parent);
        if (stripped.equals(fallbackTranscriptId)) {
            return stripped;
        }
        return stripped.isEmpty() ? fallbackTranscriptId : stripped;
    }

    private static String firstNonEmpty(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null) {
                String trimmed = value.trim();
                if (!trimmed.isEmpty() && !trimmed.equals(".")) {
                    return trimmed;
                }
            }
        }
        return "";
    }

    /** Diagnostics helper: describe what the index contains. */
    public String describe() {
        StringBuilder builder = new StringBuilder();
        builder.append(getGeneCount()).append(" genes, ")
            .append(getTranscriptCount()).append(" transcripts");
        if (isEmpty()) {
            builder.append(" (no transcript-to-gene links found)");
        }
        return builder.toString();
    }

    static void logFailure(String message, Exception error) {
        logger.log(Level.FINE, message, error);
    }
}
