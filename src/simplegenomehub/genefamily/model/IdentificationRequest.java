package simplegenomehub.genefamily.model;

import simplegenomehub.model.SpeciesInfo;

import java.io.File;

/**
 * Everything the identification step needs: which family, which proteome, which thresholds.
 *
 * <p>BLASTP has no on/off switch on purpose — completeness is preferred over speed, so both
 * channels run whenever the seed actually carries protein sequences. A seed that is only an
 * HMM cannot be BLASTed, and the service reports that as a note instead of silently
 * dropping a channel.</p>
 */
public final class IdentificationRequest {

    /** How the HMMER significance threshold is chosen. */
    public enum CutoffMode {
        /** Use the GA/TC cut-offs stored inside the Pfam model ({@code --cut_tc}). */
        HMM_CUTOFFS,
        /** Use an explicit E-value supplied by the user. */
        EVALUE
    }

    /** How the two channels are combined. */
    public enum MergeMode {
        UNION("Union (recommended)"),
        INTERSECTION("Intersection (stricter)"),
        HMMER_ONLY("HMMER only"),
        BLASTP_ONLY("BLASTP only");

        private final String label;

        MergeMode(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final SpeciesInfo species;
    private final FamilySeed seed;
    private final String familyName;
    private final File proteinQueryFile;

    private int threads = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
    private CutoffMode cutoffMode = CutoffMode.HMM_CUTOFFS;
    private double hmmEvalue = 1e-5;
    private double minDomainCoverage = 0.5;
    private boolean requireCompleteDomain = true;

    private double blastMinIdentity = 30.0;
    private double blastMinQueryCoverage = 0.0;
    private double blastEvalue = 1e-5;
    private int blastMaxTargets = 500;

    private MergeMode mergeMode = MergeMode.UNION;

    public IdentificationRequest(SpeciesInfo species, FamilySeed seed, String familyName,
                                 File proteinQueryFile) {
        this.species = species;
        this.seed = seed;
        this.familyName = familyName == null ? "" : familyName;
        this.proteinQueryFile = proteinQueryFile;
    }

    public SpeciesInfo getSpecies() {
        return species;
    }

    public FamilySeed getSeed() {
        return seed;
    }

    public String getFamilyName() {
        return familyName;
    }

    public File getProteinQueryFile() {
        return proteinQueryFile;
    }

    public int getThreads() {
        return threads;
    }

    public void setThreads(int value) {
        this.threads = Math.max(1, value);
    }

    public CutoffMode getCutoffMode() {
        return cutoffMode;
    }

    public void setCutoffMode(CutoffMode value) {
        this.cutoffMode = value == null ? CutoffMode.HMM_CUTOFFS : value;
    }

    public double getHmmEvalue() {
        return hmmEvalue;
    }

    public void setHmmEvalue(double value) {
        if (value > 0) {
            this.hmmEvalue = value;
        }
    }

    public double getMinDomainCoverage() {
        return minDomainCoverage;
    }

    public void setMinDomainCoverage(double value) {
        this.minDomainCoverage = Math.max(0.0, Math.min(1.0, value));
    }

    public boolean isRequireCompleteDomain() {
        return requireCompleteDomain;
    }

    public void setRequireCompleteDomain(boolean value) {
        this.requireCompleteDomain = value;
    }

    public double getBlastMinIdentity() {
        return blastMinIdentity;
    }

    public void setBlastMinIdentity(double value) {
        this.blastMinIdentity = Math.max(0.0, Math.min(100.0, value));
    }

    /** Fractional query coverage, 0..1. */
    public double getBlastMinQueryCoverage() {
        return blastMinQueryCoverage;
    }

    public void setBlastMinQueryCoverage(double value) {
        this.blastMinQueryCoverage = Math.max(0.0, Math.min(1.0, value));
    }

    public double getBlastEvalue() {
        return blastEvalue;
    }

    public void setBlastEvalue(double value) {
        if (value > 0) {
            this.blastEvalue = value;
        }
    }

    public int getBlastMaxTargets() {
        return blastMaxTargets;
    }

    public void setBlastMaxTargets(int value) {
        this.blastMaxTargets = Math.max(1, value);
    }

    public MergeMode getMergeMode() {
        return mergeMode;
    }

    public void setMergeMode(MergeMode value) {
        this.mergeMode = value == null ? MergeMode.UNION : value;
    }

    /** BLASTP can only run when the seed carries sequences. */
    public boolean canRunBlast() {
        return seed != null && seed.hasSeedPeptides();
    }

    /** Human readable summary of the thresholds, written to the run metadata. */
    public String describeThresholds() {
        StringBuilder builder = new StringBuilder();
        if (seed != null && seed.hasHmm()) {
            builder.append(cutoffMode == CutoffMode.HMM_CUTOFFS
                ? "HMMER: --cut_tc (GA/TC from model)"
                : "HMMER: E <= " + hmmEvalue);
            builder.append("; min domain coverage ").append(minDomainCoverage);
            builder.append("; complete domain required ").append(requireCompleteDomain);
        }
        if (canRunBlast()) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append("BLASTP: identity >= ").append(blastMinIdentity).append("%")
                .append("; query coverage >= ").append(Math.round(blastMinQueryCoverage * 100)).append("%")
                .append("; E <= ").append(blastEvalue)
                .append("; max targets ").append(blastMaxTargets);
        }
        if (builder.length() > 0) {
            builder.append('\n');
        }
        builder.append("Merge: ").append(mergeMode.name());
        return builder.toString();
    }
}
