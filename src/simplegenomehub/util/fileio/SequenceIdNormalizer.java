package simplegenomehub.util.fileio;

/**
 * Normalises the identifiers found in the FASTA files SimpleGenomeHub writes.
 *
 * <p>Sequence files produced during import carry the feature suffix TBtools appends
 * ({@code _transcript}, {@code _cds}, {@code _protein}) and sometimes a description after
 * the identifier. Search tools echo whatever they were given, so every hit coming back
 * from {@code hmmsearch} or {@code blastp} has to be reduced to the bare identifier
 * before it can be matched against the annotation.</p>
 *
 * <p>{@link CachedSequenceLookup} performs the same reduction privately; the rules are
 * mirrored here so the gene-family modules do not duplicate them.</p>
 */
public final class SequenceIdNormalizer {

    private static final String[] COMMON_SUFFIXES = {"_transcript", "_cds", "_protein"};

    private SequenceIdNormalizer() {
    }

    /** Extracts the bare identifier from a FASTA header line (leading {@code >} allowed). */
    public static String headerToId(String header) {
        if (header == null) {
            return "";
        }
        String trimmed = header.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.charAt(0) == '>') {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        // Keep the token before the first whitespace and before any "[feature" marker.
        String token = trimmed.split("\\s+")[0];
        int bracket = token.indexOf('[');
        if (bracket > 0) {
            token = token.substring(0, bracket);
        }
        return token;
    }

    /** Drops the {@code _transcript}/{@code _cds}/{@code _protein} suffix when present. */
    public static String stripCommonSuffix(String id) {
        if (id == null) {
            return "";
        }
        String trimmed = id.trim();
        for (String suffix : COMMON_SUFFIXES) {
            if (trimmed.length() > suffix.length()
                && trimmed.toLowerCase().endsWith(suffix)) {
                return trimmed.substring(0, trimmed.length() - suffix.length());
            }
        }
        return trimmed;
    }

    /**
     * Strips the namespace prefixes GFF3 files put in front of identifiers
     * ({@code gene:}, {@code transcript:}, {@code mRNA:}). Prefixes are only removed when
     * the remainder is not empty, so an identifier that genuinely contains a colon survives.
     */
    public static String stripGffNamespace(String id) {
        if (id == null) {
            return "";
        }
        String trimmed = id.trim();
        int colon = trimmed.indexOf(':');
        if (colon <= 0 || colon == trimmed.length() - 1) {
            return trimmed;
        }
        String prefix = trimmed.substring(0, colon).toLowerCase();
        if (prefix.equals("gene") || prefix.equals("transcript") || prefix.equals("mrna")
            || prefix.equals("rna") || prefix.equals("cds") || prefix.equals("exon")) {
            return trimmed.substring(colon + 1);
        }
        return trimmed;
    }

    /** Header to bare identifier, suffix removed. */
    public static String primaryId(String header) {
        return stripCommonSuffix(headerToId(header));
    }

    public static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
