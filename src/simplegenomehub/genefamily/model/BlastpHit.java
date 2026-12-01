package simplegenomehub.genefamily.model;

import simplegenomehub.util.fileio.SequenceIdNormalizer;

/**
 * One line of a {@code blastp -outfmt 6} result.
 *
 * <p>The tabular format reports alignment coordinates, so query coverage is computed from
 * {@code queryStart}/{@code queryEnd} against the query length rather than trusting a
 * pre-computed column that older BLAST+ builds do not emit.</p>
 */
public final class BlastpHit {

    private final String queryId;
    private final String subjectId;
    private final double percentIdentity;
    private final int alignmentLength;
    private final int mismatches;
    private final int gapOpenings;
    private final int queryStart;
    private final int queryEnd;
    private final int subjectStart;
    private final int subjectEnd;
    private final double evalue;
    private final double bitScore;
    private final int queryLength;
    private final int subjectLength;

    public BlastpHit(String queryId, String subjectId, double percentIdentity, int alignmentLength,
                     int mismatches, int gapOpenings, int queryStart, int queryEnd,
                     int subjectStart, int subjectEnd, double evalue, double bitScore,
                     int queryLength, int subjectLength) {
        this.queryId = queryId == null ? "" : queryId;
        this.subjectId = subjectId == null ? "" : subjectId;
        this.percentIdentity = percentIdentity;
        this.alignmentLength = alignmentLength;
        this.mismatches = mismatches;
        this.gapOpenings = gapOpenings;
        this.queryStart = queryStart;
        this.queryEnd = queryEnd;
        this.subjectStart = subjectStart;
        this.subjectEnd = subjectEnd;
        this.evalue = evalue;
        this.bitScore = bitScore;
        this.queryLength = queryLength;
        this.subjectLength = subjectLength;
    }

    public String getQueryId() {
        return queryId;
    }

    /** Subject identifier reduced to the bare transcript id. */
    public String getSubjectTranscriptId() {
        return SequenceIdNormalizer.primaryId(subjectId);
    }

    public String getSubjectId() {
        return subjectId;
    }

    public double getPercentIdentity() {
        return percentIdentity;
    }

    public int getAlignmentLength() {
        return alignmentLength;
    }

    public int getMismatches() {
        return mismatches;
    }

    public int getGapOpenings() {
        return gapOpenings;
    }

    public int getQueryStart() {
        return queryStart;
    }

    public int getQueryEnd() {
        return queryEnd;
    }

    public int getSubjectStart() {
        return subjectStart;
    }

    public int getSubjectEnd() {
        return subjectEnd;
    }

    public double getEvalue() {
        return evalue;
    }

    public double getBitScore() {
        return bitScore;
    }

    public int getQueryLength() {
        return queryLength;
    }

    public int getSubjectLength() {
        return subjectLength;
    }

    /** Query-side coverage, 0..1, derived from the alignment span. */
    public double getQueryCoverage() {
        if (queryLength <= 0 || queryStart <= 0 || queryEnd <= 0) {
            return 0.0;
        }
        int span = Math.abs(queryEnd - queryStart) + 1;
        return Math.min(1.0, span / (double) queryLength);
    }
}
