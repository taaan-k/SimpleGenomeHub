package simplegenomehub.genefamily.model;

import simplegenomehub.util.fileio.SequenceIdNormalizer;

/**
 * One row of a {@code hmmsearch --domtblout} table: a single domain hit.
 *
 * <p>The domtblout format is a whitespace-separated table with 22 fixed columns followed
 * by a free-text description. Coordinates are 1-based and inclusive, and the HMM columns
 * are relative to the profile, which is what makes the domain-coverage filter meaningful.</p>
 */
public final class HmmDomainHit {

    private final String targetName;
    private final String targetAccession;
    private final int targetLength;
    private final String queryName;
    private final String queryAccession;
    private final int queryLength;
    private final double fullEvalue;
    private final double fullScore;
    private final int domainIndex;
    private final int domainCount;
    private final double conditionalEvalue;
    private final double independentEvalue;
    private final double domainScore;
    private final int hmmFrom;
    private final int hmmTo;
    private final int alignmentFrom;
    private final int alignmentTo;
    private final int envelopeFrom;
    private final int envelopeTo;

    private HmmDomainHit(Builder builder) {
        this.targetName = builder.targetName;
        this.targetAccession = builder.targetAccession;
        this.targetLength = builder.targetLength;
        this.queryName = builder.queryName;
        this.queryAccession = builder.queryAccession;
        this.queryLength = builder.queryLength;
        this.fullEvalue = builder.fullEvalue;
        this.fullScore = builder.fullScore;
        this.domainIndex = builder.domainIndex;
        this.domainCount = builder.domainCount;
        this.conditionalEvalue = builder.conditionalEvalue;
        this.independentEvalue = builder.independentEvalue;
        this.domainScore = builder.domainScore;
        this.hmmFrom = builder.hmmFrom;
        this.hmmTo = builder.hmmTo;
        this.alignmentFrom = builder.alignmentFrom;
        this.alignmentTo = builder.alignmentTo;
        this.envelopeFrom = builder.envelopeFrom;
        this.envelopeTo = builder.envelopeTo;
    }

    public String getTargetName() {
        return targetName;
    }

    /** Target identifier reduced to the bare transcript id. */
    public String getTargetId() {
        return SequenceIdNormalizer.primaryId(targetName);
    }

    public String getTargetAccession() {
        return targetAccession;
    }

    public int getTargetLength() {
        return targetLength;
    }

    public String getQueryName() {
        return queryName;
    }

    public String getQueryAccession() {
        return queryAccession;
    }

    /** Profile length; the denominator for every coverage figure. */
    public int getQueryLength() {
        return queryLength;
    }

    public double getFullEvalue() {
        return fullEvalue;
    }

    public double getFullScore() {
        return fullScore;
    }

    public int getDomainIndex() {
        return domainIndex;
    }

    public int getDomainCount() {
        return domainCount;
    }

    public double getConditionalEvalue() {
        return conditionalEvalue;
    }

    public double getIndependentEvalue() {
        return independentEvalue;
    }

    public double getDomainScore() {
        return domainScore;
    }

    public int getHmmFrom() {
        return hmmFrom;
    }

    public int getHmmTo() {
        return hmmTo;
    }

    public int getAlignmentFrom() {
        return alignmentFrom;
    }

    public int getAlignmentTo() {
        return alignmentTo;
    }

    public int getEnvelopeFrom() {
        return envelopeFrom;
    }

    public int getEnvelopeTo() {
        return envelopeTo;
    }

    /**
     * Fraction of the family model this domain matches, 0..1.
     *
     * <p>The model coordinates are {@code hmmFrom}/{@code hmmTo}; the alignment and envelope
     * columns are coordinates on the target protein and say nothing about how much of the
     * model was matched. Using them here would make every plant protein look perfectly
     * covered, which is why this value is derived from the HMM side only.</p>
     */
    public double getProfileCoverage() {
        if (queryLength <= 0 || hmmFrom <= 0 || hmmTo <= 0) {
            return 0.0;
        }
        int span = Math.abs(hmmTo - hmmFrom) + 1;
        return Math.min(1.0, span / (double) queryLength);
    }

    /** Length of the aligned region on the target protein, in residues. */
    public int getTargetSpan() {
        if (alignmentFrom <= 0 || alignmentTo <= 0) {
            return 0;
        }
        return Math.abs(alignmentTo - alignmentFrom) + 1;
    }

    /**
     * True when the domain matches nearly the whole model. A protein that matches only a
     * fragment of the family model is usually a false positive, which is why the
     * identification step can require a complete domain.
     */
    public boolean isCompletelyCovered() {
        if (queryLength <= 0 || hmmFrom <= 0 || hmmTo <= 0) {
            return false;
        }
        return hmmFrom <= Math.max(1.0, queryLength * 0.15)
            && hmmTo >= queryLength * 0.85;
    }

    /** Fluent builder; the parser fills only the fields the table actually provides. */
    public static final class Builder {
        private String targetName = "";
        private String targetAccession = "-";
        private int targetLength;
        private String queryName = "";
        private String queryAccession = "-";
        private int queryLength;
        private double fullEvalue = Double.NaN;
        private double fullScore = Double.NaN;
        private int domainIndex;
        private int domainCount;
        private double conditionalEvalue = Double.NaN;
        private double independentEvalue = Double.NaN;
        private double domainScore = Double.NaN;
        private int hmmFrom;
        private int hmmTo;
        private int alignmentFrom;
        private int alignmentTo;
        private int envelopeFrom;
        private int envelopeTo;

        public Builder targetName(String value) { this.targetName = value; return this; }
        public Builder targetAccession(String value) { this.targetAccession = value; return this; }
        public Builder targetLength(int value) { this.targetLength = value; return this; }
        public Builder queryName(String value) { this.queryName = value; return this; }
        public Builder queryAccession(String value) { this.queryAccession = value; return this; }
        public Builder queryLength(int value) { this.queryLength = value; return this; }
        public Builder fullEvalue(double value) { this.fullEvalue = value; return this; }
        public Builder fullScore(double value) { this.fullScore = value; return this; }
        public Builder domainIndex(int value) { this.domainIndex = value; return this; }
        public Builder domainCount(int value) { this.domainCount = value; return this; }
        public Builder conditionalEvalue(double value) { this.conditionalEvalue = value; return this; }
        public Builder independentEvalue(double value) { this.independentEvalue = value; return this; }
        public Builder domainScore(double value) { this.domainScore = value; return this; }
        public Builder hmmFrom(int value) { this.hmmFrom = value; return this; }
        public Builder hmmTo(int value) { this.hmmTo = value; return this; }
        public Builder alignmentFrom(int value) { this.alignmentFrom = value; return this; }
        public Builder alignmentTo(int value) { this.alignmentTo = value; return this; }
        public Builder envelopeFrom(int value) { this.envelopeFrom = value; return this; }
        public Builder envelopeTo(int value) { this.envelopeTo = value; return this; }

        public HmmDomainHit build() {
            return new HmmDomainHit(this);
        }
    }
}
