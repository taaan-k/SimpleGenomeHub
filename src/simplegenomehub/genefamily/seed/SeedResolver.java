package simplegenomehub.genefamily.seed;

import simplegenomehub.genefamily.GeneFamilyStorage;
import simplegenomehub.genefamily.SpeciesProteome;
import simplegenomehub.genefamily.model.FamilySeed;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.SequenceIdNormalizer;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;

/**
 * Resolves the two queries the identification step needs.
 *
 * <p>The two sides are independent, which is what the UI shows:</p>
 *
 * <ul>
 *   <li><b>Seed sequences</b> — FASTA text pasted by the user, or a list of gene/transcript
 *       identifiers resolved against a genome. When none is given but a Pfam model is, the Pfam
 *       seed alignment supplies them, so BLASTP still runs instead of being silently skipped.</li>
 *   <li><b>Family model</b> — a Pfam profile downloaded through InterPro, or a local
 *       {@code .hmm} file.</li>
 * </ul>
 *
 * <p>Both artefacts are copied into {@code <family>/seeds/} under fixed names and described in
 * {@code seed-source.txt}, so a project stays reproducible after the Pfam cache is cleared.</p>
 */
public final class SeedResolver {

    private static final Logger logger = Logger.getLogger(SeedResolver.class.getName());

    public static final String HMM_FILE_NAME = "family.hmm";
    public static final String SEED_ALIGNMENT_FILE_NAME = "family.seed.sto";
    public static final String SEED_PEPTIDE_FILE_NAME = "seed.pep.fa";
    public static final String SOURCE_NOTE_FILE_NAME = "seed-source.txt";

    private static final DateTimeFormatter STAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Where the BLASTP query should come from. */
    public enum SequenceChoice {
        NONE,
        /** FASTA text typed or pasted into the dialog. */
        FASTA_TEXT,
        /** Identifiers that were already resolved to transcripts against a genome. */
        GENE_IDS
    }

    /** Where the HMMER query should come from. */
    public enum ModelChoice {
        NONE,
        PFAM,
        LOCAL_HMM
    }

    /** Everything the dialog collected, kept in two independent halves. */
    public static final class Request {
        private SequenceChoice sequenceChoice = SequenceChoice.NONE;
        private String seedFastaText = "";
        private List<String> transcriptIds = new ArrayList<>();
        private SpeciesInfo sequenceSpecies;

        private ModelChoice modelChoice = ModelChoice.NONE;
        private String pfamAccession = "";
        private File localHmmFile;
        private boolean forceRefresh;

        public void setSequenceChoice(SequenceChoice value) {
            this.sequenceChoice = value == null ? SequenceChoice.NONE : value;
        }

        public SequenceChoice getSequenceChoice() {
            return sequenceChoice;
        }

        public void setSeedFastaText(String value) {
            this.seedFastaText = value == null ? "" : value;
        }

        public String getSeedFastaText() {
            return seedFastaText;
        }

        public void setTranscriptIds(List<String> value) {
            this.transcriptIds = value == null ? new ArrayList<>() : new ArrayList<>(value);
        }

        public List<String> getTranscriptIds() {
            return transcriptIds;
        }

        /** Genome the identifiers belong to; defaults to the genome being analysed. */
        public void setSequenceSpecies(SpeciesInfo value) {
            this.sequenceSpecies = value;
        }

        public SpeciesInfo getSequenceSpecies() {
            return sequenceSpecies;
        }

        public void setModelChoice(ModelChoice value) {
            this.modelChoice = value == null ? ModelChoice.NONE : value;
        }

        public ModelChoice getModelChoice() {
            return modelChoice;
        }

        public void setPfamAccession(String value) {
            this.pfamAccession = value == null ? "" : value;
        }

        public String getPfamAccession() {
            return pfamAccession;
        }

        public void setLocalHmmFile(File value) {
            this.localHmmFile = value;
        }

        public File getLocalHmmFile() {
            return localHmmFile;
        }

        public void setForceRefresh(boolean value) {
            this.forceRefresh = value;
        }

        public boolean isForceRefresh() {
            return forceRefresh;
        }
    }

    private SeedResolver() {
    }

    /**
     * Resolves both sides and stores the artefacts under {@code <workspace>/seeds/}.
     *
     * <p>The workspace is temporary by design: a run is exploratory, and the genome database only
     * receives data when the user saves a gene set.</p>
     *
     * @param workspace temporary workspace directory; created when missing
     * @param progress  receives short progress lines; may be {@code null}
     */
    public static FamilySeed resolve(SpeciesInfo species, File workspace, Request request,
                                     Consumer<String> progress) throws Exception {
        if (species == null) {
            throw new IllegalArgumentException("A genome is required.");
        }
        if (request == null) {
            throw new IllegalArgumentException("No seed was specified.");
        }
        if (workspace == null) {
            throw new IllegalArgumentException("A temporary workspace is required.");
        }
        File seedsDir = GeneFamilyStorage.seedsDirectory(workspace);

        List<String> warnings = new ArrayList<>();
        String suggestedName = "";

        // ---------------------------------------------------------------- model side
        File hmmFile = null;
        String modelDescription = "";
        String accession = "";
        String cutoffSummary = "";
        File pfamPeptides = null;
        File seedAlignment = null;

        if (request.getModelChoice() == ModelChoice.PFAM) {
            String requested = request.getPfamAccession();
            if (GeneFamilyStorage.normalizeAccession(requested).isEmpty()) {
                throw new IOException("Please enter a Pfam accession, for example PF04755.");
            }
            if (progress != null) {
                progress.accept("Fetching " + requested + " from InterPro"
                    + " (cached once downloaded)...");
            }
            PfamSeedFetcher.FetchResult fetched =
                PfamSeedFetcher.fetch(requested, request.isForceRefresh());
            warnings.addAll(fetched.getMessages());
            PfamSeedFetcher.PfamFamilyInfo info = fetched.getInfo();

            if (fetched.getHmmFile() != null) {
                File target = new File(seedsDir, HMM_FILE_NAME);
                copyFile(fetched.getHmmFile(), target);
                hmmFile = target;
            }
            if (fetched.getSeedPeptideFile() != null) {
                pfamPeptides = fetched.getSeedPeptideFile();
            }
            if (fetched.getSeedAlignmentFile() != null) {
                File target = new File(seedsDir, SEED_ALIGNMENT_FILE_NAME);
                copyFile(fetched.getSeedAlignmentFile(), target);
                seedAlignment = target;
            }
            modelDescription = info == null ? requested : info.displayName();
            accession = info == null ? requested : info.getAccession();
            cutoffSummary = info == null ? "" : info.cutoffSummary();
            if (info != null && !info.getEntryId().isEmpty()) {
                suggestedName = info.getEntryId();
            }
            if (suggestedName.isEmpty()) {
                suggestedName = GeneFamilyStorage.normalizeAccession(requested);
            }

        } else if (request.getModelChoice() == ModelChoice.LOCAL_HMM) {
            File source = request.getLocalHmmFile();
            if (source == null || !source.isFile()) {
                throw new IOException("Please choose an HMM file.");
            }
            if (progress != null) {
                progress.accept("Reading " + source.getName() + "...");
            }
            File target = new File(seedsDir, HMM_FILE_NAME);
            if (looksGzipped(source)) {
                try (InputStream input = new GZIPInputStream(new FileInputStream(source));
                     OutputStream output = new FileOutputStream(target)) {
                    copyStream(input, output);
                }
            } else {
                copyFile(source, target);
            }
            String text = readFirstKilobytes(target, 64 * 1024);
            if (!text.contains("HMMER") && !text.contains("HMM ")) {
                throw new IOException("This file does not look like an HMMER model: "
                    + source.getName());
            }
            hmmFile = target;
            String modelName = pickHmmField(text, "NAME");
            accession = pickHmmField(text, "ACC");
            String description = pickHmmField(text, "DESC");
            if (modelName.isEmpty()) {
                modelName = baseName(source.getName());
            }
            modelDescription = description.isEmpty() ? modelName
                : modelName + " - " + description;
            if (!accession.isEmpty()) {
                modelDescription = modelDescription + " (" + accession + ")";
            }
            suggestedName = modelName;
        }

        // ------------------------------------------------------------- sequence side
        File userPeptides = null;
        FamilySeed.SequenceSource sequenceSource = FamilySeed.SequenceSource.NONE;

        if (request.getSequenceChoice() == SequenceChoice.FASTA_TEXT) {
            String text = request.getSeedFastaText();
            if (text == null || text.trim().isEmpty()) {
                throw new IOException("No FASTA text was provided.");
            }
            File target = new File(seedsDir, SEED_PEPTIDE_FILE_NAME);
            writePastedFasta(text, target);
            int count = SpeciesProteome.countSequences(target);
            if (count == 0) {
                throw new IOException("The pasted text contains no FASTA records "
                    + "(a record starts with '>').");
            }
            userPeptides = target;
            sequenceSource = FamilySeed.SequenceSource.FASTA_TEXT;
            if (progress != null) {
                progress.accept("Using " + count + " pasted seed sequence(s).");
            }

        } else if (request.getSequenceChoice() == SequenceChoice.GENE_IDS) {
            List<String> ids = request.getTranscriptIds();
            if (ids == null || ids.isEmpty()) {
                throw new IOException("No gene identifiers were provided.");
            }
            SpeciesInfo sourceSpecies = request.getSequenceSpecies() == null
                ? species : request.getSequenceSpecies();
            if (progress != null) {
                progress.accept("Collecting proteins for " + ids.size() + " identifier(s) from "
                    + sourceSpecies.getSpeciesName() + "...");
            }
            File target = new File(seedsDir, SEED_PEPTIDE_FILE_NAME);
            userPeptides = extractProteins(sourceSpecies, ids, target, warnings, progress);
            sequenceSource = FamilySeed.SequenceSource.GENE_IDS;
        }

        // Pfam seeds are the fallback, never an override of the user's own sequences.
        File finalPeptides;
        if (userPeptides != null) {
            finalPeptides = userPeptides;
            if (pfamPeptides != null) {
                warnings.add("Your own seed sequences were used for BLASTP; the Pfam seed "
                    + "alignment only supplied the profile model.");
            }
        } else if (pfamPeptides != null) {
            File target = new File(seedsDir, SEED_PEPTIDE_FILE_NAME);
            copyFile(pfamPeptides, target);
            finalPeptides = target;
            sequenceSource = FamilySeed.SequenceSource.PFAM_SEED_ALIGNMENT;
            warnings.add("No seed sequences were supplied, so the Pfam seed alignment provides "
                + "the BLASTP query.");
        } else {
            finalPeptides = null;
        }

        FamilySeed.ModelSource modelSource = hmmFile == null
            ? FamilySeed.ModelSource.NONE
            : (request.getModelChoice() == ModelChoice.PFAM
                ? FamilySeed.ModelSource.PFAM : FamilySeed.ModelSource.LOCAL_HMM);

        int seedCount = finalPeptides == null ? 0 : SpeciesProteome.countSequences(finalPeptides);

        if (hmmFile == null && finalPeptides == null) {
            throw new IOException("Nothing to search with. Provide seed sequences, a family model, "
                + "or both.");
        }
        if (hmmFile == null) {
            warnings.add("No family model was supplied, so only BLASTP runs. Add a Pfam accession "
                + "or a local .hmm file to also run HMMER.");
        }
        if (finalPeptides == null) {
            warnings.add("No protein sequences are available, so only HMMER runs.");
        }
        if (suggestedName.isEmpty()) {
            suggestedName = accession.isEmpty() ? "Family" : accession;
        }

        writeSourceNote(seedsDir, sequenceSource, modelSource, accession,
            hmmFile, finalPeptides, seedAlignment, seedCount, warnings);

        return FamilySeed.create(sequenceSource, modelSource, suggestedName, modelDescription,
            accession, cutoffSummary, hmmFile, finalPeptides, seedCount, warnings);
    }

    // ------------------------------------------------------------------ helpers

    /** Writes pasted FASTA after normalising line endings and dropping leading blank lines. */
    private static void writePastedFasta(String text, File target) throws IOException {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder builder = new StringBuilder(normalized.length());
        boolean started = false;
        for (String line : normalized.split("\n", -1)) {
            String trimmed = line.trim();
            if (!started) {
                if (trimmed.isEmpty()) {
                    continue;
                }
                started = true;
            }
            builder.append(trimmed).append('\n');
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(target))) {
            writer.write(builder.toString());
        }
    }

    private static File extractProteins(SpeciesInfo sourceSpecies, List<String> ids, File target,
                                        List<String> warnings, Consumer<String> progress)
            throws Exception {
        Set<String> wanted = new LinkedHashSet<>();
        for (String id : ids) {
            String normalized = SequenceIdNormalizer.stripCommonSuffix(id);
            if (!normalized.isEmpty()) {
                wanted.add(normalized);
            }
        }
        if (wanted.isEmpty()) {
            throw new IOException("None of the supplied identifiers is usable.");
        }
        List<File> candidates = new ArrayList<>();
        File representative = SpeciesProteome.representativeFile(sourceSpecies);
        File all = SpeciesProteome.allProteinsFile(sourceSpecies);
        if (representative.isFile()) {
            candidates.add(representative);
        }
        if (all.isFile()) {
            candidates.add(all);
        }
        if (candidates.isEmpty()) {
            candidates.add(SpeciesProteome.resolve(sourceSpecies, false, progress));
        }

        Set<String> missing = SpeciesProteome.writeSubset(candidates, wanted, target);
        if (SpeciesProteome.countSequences(target) == 0) {
            throw new IOException("None of the identifiers could be found in the protein sequences "
                + "of " + sourceSpecies.getSpeciesName() + ".");
        }
        if (!missing.isEmpty()) {
            warnings.add(missing.size() + " of " + wanted.size()
                + " identifiers had no protein sequence and were skipped.");
        }
        return target;
    }

    private static void writeSourceNote(File seedsDir, FamilySeed.SequenceSource sequenceSource,
                                        FamilySeed.ModelSource modelSource, String accession,
                                        File hmm, File peptides, File alignment, int seedCount,
                                        List<String> warnings) {
        File target = new File(seedsDir, SOURCE_NOTE_FILE_NAME);
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(target))) {
            writer.write("resolved = " + LocalDateTime.now().format(STAMP));
            writer.newLine();
            writer.write("sequence source = " + sequenceSource.getLabel());
            writer.newLine();
            writer.write("model source = " + modelSource.getLabel()
                + (accession.isEmpty() ? "" : " (" + accession + ")"));
            writer.newLine();
            writer.write("hmm = " + (hmm == null ? "(none)" : hmm.getName()));
            writer.newLine();
            writer.write("seed peptides = " + (peptides == null ? "(none)" : peptides.getName()));
            writer.newLine();
            writer.write("seed alignment = " + (alignment == null ? "(none)" : alignment.getName()));
            writer.newLine();
            writer.write("seed sequences = " + seedCount);
            writer.newLine();
            for (String warning : warnings) {
                writer.write("note = " + warning.replace('\n', ' '));
                writer.newLine();
            }
        } catch (IOException ex) {
            logger.log(Level.WARNING, "Could not write the seed source note", ex);
        }
    }

    private static void copyFile(File source, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (InputStream input = new FileInputStream(source);
             OutputStream output = new FileOutputStream(target)) {
            copyStream(input, output);
        }
    }

    private static void copyStream(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = input.read(buffer)) > 0) {
            output.write(buffer, 0, read);
        }
    }

    private static boolean looksGzipped(File file) {
        try (InputStream input = new FileInputStream(file)) {
            int first = input.read();
            int second = input.read();
            return first == 0x1F && second == 0x8B;
        } catch (IOException ex) {
            return false;
        }
    }

    private static String readFirstKilobytes(File file, int limit) {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null && builder.length() < limit) {
                builder.append(line).append('\n');
            }
        } catch (IOException ex) {
            logger.log(Level.FINE, "Could not read " + file.getName(), ex);
        }
        return builder.toString();
    }

    /** Reads a header field such as {@code NAME} from the top of an HMM file. */
    private static String pickHmmField(String hmmText, String field) {
        String[] lines = hmmText.split("\\r?\\n");
        for (String line : lines) {
            if (line.startsWith("//")) {
                break;
            }
            if (line.startsWith(field + " ")) {
                return line.substring(field.length()).trim();
            }
        }
        return "";
    }

    private static String baseName(String name) {
        if (name == null) {
            return "";
        }
        String base = name;
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        base = base.replaceAll("(?i)[._-]?(pep|protein|proteins|faa|fa|fasta|gene|genes|set)$", "");
        base = base.replaceAll("[._-]+$", "");
        return base.isEmpty() ? "" : base;
    }
}
