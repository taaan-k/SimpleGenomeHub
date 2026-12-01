package simplegenomehub.genefamily.model;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the identification step searches with.
 *
 * <p>Two independent things are needed, and keeping them apart is the whole point:</p>
 *
 * <ul>
 *   <li><b>Seed sequences</b> — the query for BLASTP. They come from the user's own protein
 *       file, from an existing gene set, or from the seed alignment of the Pfam model when the
 *       user supplied no sequences.</li>
 *   <li><b>A family model</b> — the query for HMMER. It comes from a Pfam accession or from a
 *       local {@code .hmm} file.</li>
 * </ul>
 *
 * <p>Each side can be absent; only one of them has to be present. When both are present the two
 * searches run and their results are combined.</p>
 */
public final class FamilySeed {

    /** Where the BLASTP query came from. */
    public enum SequenceSource {
        NONE("no sequences"),
        FASTA_TEXT("pasted FASTA"),
        GENE_IDS("gene IDs"),
        PFAM_SEED_ALIGNMENT("Pfam seed alignment");

        private final String label;

        SequenceSource(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    /** Where the HMMER query came from. */
    public enum ModelSource {
        NONE("no model"),
        PFAM("Pfam accession"),
        LOCAL_HMM("local HMM file");

        private final String label;

        ModelSource(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final SequenceSource sequenceSource;
    private final ModelSource modelSource;
    private final String suggestedName;
    private final String modelDescription;
    private final String accession;
    private final String cutoffSummary;
    private final File hmmFile;
    private final File seedPeptideFile;
    private final int seedSequenceCount;
    private final List<String> warnings;

    private FamilySeed(SequenceSource sequenceSource, ModelSource modelSource, String suggestedName,
                       String modelDescription, String accession, String cutoffSummary,
                       File hmmFile, File seedPeptideFile, int seedSequenceCount,
                       List<String> warnings) {
        this.sequenceSource = sequenceSource;
        this.modelSource = modelSource;
        this.suggestedName = suggestedName == null ? "" : suggestedName;
        this.modelDescription = modelDescription == null ? "" : modelDescription;
        this.accession = accession == null ? "" : accession;
        this.cutoffSummary = cutoffSummary == null ? "" : cutoffSummary;
        this.hmmFile = hmmFile;
        this.seedPeptideFile = seedPeptideFile;
        this.seedSequenceCount = seedSequenceCount;
        this.warnings = warnings == null ? new ArrayList<>() : new ArrayList<>(warnings);
    }

    public static FamilySeed create(SequenceSource sequenceSource, ModelSource modelSource,
                                    String suggestedName, String modelDescription,
                                    String accession, String cutoffSummary,
                                    File hmmFile, File seedPeptideFile, int seedSequenceCount,
                                    List<String> warnings) {
        return new FamilySeed(sequenceSource, modelSource, suggestedName, modelDescription, accession,
            cutoffSummary, hmmFile, seedPeptideFile, seedSequenceCount, warnings);
    }

    public SequenceSource getSequenceSource() {
        return sequenceSource;
    }

    public ModelSource getModelSource() {
        return modelSource;
    }

    /** Best available name for the gene set, derived from whatever the user selected. */
    public String getSuggestedName() {
        return suggestedName;
    }

    /** e.g. {@code PAP_fibrillin (PF04755.20)}; empty when no model was supplied. */
    public String getModelDescription() {
        return modelDescription;
    }

    public String getAccession() {
        return accession;
    }

    /** GA/TC cut-offs carried by the Pfam model, empty when unavailable. */
    public String getCutoffSummary() {
        return cutoffSummary;
    }

    public File getHmmFile() {
        return hmmFile;
    }

    public File getSeedPeptideFile() {
        return seedPeptideFile;
    }

    public int getSeedSequenceCount() {
        return seedSequenceCount;
    }

    public List<String> getWarnings() {
        return Collections.unmodifiableList(warnings);
    }

    public boolean hasHmm() {
        return hmmFile != null && hmmFile.isFile() && hmmFile.length() > 0L;
    }

    public boolean hasSeedPeptides() {
        return seedPeptideFile != null && seedPeptideFile.isFile() && seedPeptideFile.length() > 0L;
    }

    /** At least one search channel has to be usable. */
    public boolean isUsable() {
        return hasHmm() || hasSeedPeptides();
    }

    /** One line for the status strip: what will actually be searched. */
    public String describe() {
        StringBuilder builder = new StringBuilder();
        if (hasSeedPeptides()) {
            builder.append(seedSequenceCount).append(" seed protein(s) [")
                .append(sequenceSource.getLabel()).append("]");
        } else {
            builder.append("no seed proteins");
        }
        builder.append("   |   ");
        if (hasHmm()) {
            builder.append("model: ")
                .append(modelDescription.isEmpty() ? modelSource.getLabel() : modelDescription);
        } else {
            builder.append("no model");
        }
        return builder.toString();
    }

    @Override
    public String toString() {
        return describe();
    }
}
