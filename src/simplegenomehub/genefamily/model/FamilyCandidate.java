package simplegenomehub.genefamily.model;

/**
 * A candidate family member: the merged evidence from both search channels plus, once the
 * annotation has been consulted, the gene it belongs to and where that gene sits.
 *
 * <p>The class doubles as the row model of the candidate table, so the user can untick a
 * dubious hit and have that decision carried into the saved gene set.</p>
 */
public final class FamilyCandidate {

    /** Which channels reported this sequence. */
    public enum Evidence {
        HMMER("HMMER"),
        BLASTP("BLASTP"),
        BOTH("HMMER+BLAST");

        private final String label;

        Evidence(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private String transcriptId;
    private final String rawHitId;
    private final boolean fromHmm;
    private final boolean fromBlast;

    private HmmDomainHit bestDomain;
    private int domainCount;
    private BlastpHit bestBlast;
    private int blastHitCount;

    private String geneId = "";
    private String chromosome = "";
    private long start;
    private long end;
    private boolean selected = true;
    private String note = "";

    public FamilyCandidate(String transcriptId, String rawHitId, boolean fromHmm, boolean fromBlast) {
        this.transcriptId = transcriptId == null ? "" : transcriptId;
        this.rawHitId = rawHitId == null ? "" : rawHitId;
        this.fromHmm = fromHmm;
        this.fromBlast = fromBlast;
    }

    public String getTranscriptId() {
        return transcriptId;
    }

    /**
     * Replaces the hit identifier with the canonical transcript identifier once the
     * annotation has been consulted; the original string stays available as
     * {@link #getRawHitId()} for the log.
     */
    public void setTranscriptId(String value) {
        this.transcriptId = value == null ? "" : value;
    }

    public String getRawHitId() {
        return rawHitId;
    }

    public boolean isFromHmm() {
        return fromHmm;
    }

    public boolean isFromBlast() {
        return fromBlast;
    }

    public Evidence getEvidence() {
        if (fromHmm && fromBlast) {
            return Evidence.BOTH;
        }
        return fromHmm ? Evidence.HMMER : Evidence.BLASTP;
    }

    public HmmDomainHit getBestDomain() {
        return bestDomain;
    }

    public void setBestDomain(HmmDomainHit value) {
        this.bestDomain = value;
    }

    public int getDomainCount() {
        return domainCount;
    }

    public void setDomainCount(int value) {
        this.domainCount = Math.max(0, value);
    }

    public BlastpHit getBestBlast() {
        return bestBlast;
    }

    public void setBestBlast(BlastpHit value) {
        this.bestBlast = value;
    }

    public int getBlastHitCount() {
        return blastHitCount;
    }

    public void setBlastHitCount(int value) {
        this.blastHitCount = Math.max(0, value);
    }

    public String getGeneId() {
        return geneId;
    }

    public void setGeneId(String value) {
        this.geneId = value == null ? "" : value;
    }

    public String getChromosome() {
        return chromosome;
    }

    public void setChromosome(String value) {
        this.chromosome = value == null ? "" : value;
    }

    public long getStart() {
        return start;
    }

    public void setStart(long value) {
        this.start = value;
    }

    public long getEnd() {
        return end;
    }

    public void setEnd(long value) {
        this.end = value;
    }

    public boolean hasCoordinate() {
        return !chromosome.isEmpty() && start >= 1 && end >= start;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean value) {
        this.selected = value;
    }

    /** Non-fatal remark shown in the table, e.g. an identifier that could not be located. */
    public String getNote() {
        return note;
    }

    public void setNote(String value) {
        this.note = value == null ? "" : value;
    }

    /** Best available significance value, used to sort the table. */
    public double getSortEvalue() {
        if (bestDomain != null && !Double.isNaN(bestDomain.getFullEvalue())) {
            return bestDomain.getFullEvalue();
        }
        if (bestBlast != null) {
            return bestBlast.getEvalue();
        }
        return Double.MAX_VALUE;
    }

    public double getDomainCoverage() {
        return bestDomain == null ? 0.0 : bestDomain.getProfileCoverage();
    }

    public double getIdentityPercent() {
        return bestBlast == null ? 0.0 : bestBlast.getPercentIdentity();
    }

    public double getBlastQueryCoverage() {
        return bestBlast == null ? 0.0 : bestBlast.getQueryCoverage();
    }

    public String getLocationLabel() {
        if (!hasCoordinate()) {
            return "";
        }
        return chromosome + ":" + start + "-" + end;
    }
}
