package simplegenomehub.genefamily;

import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.SequenceIdNormalizer;
import simplegenomehub.util.fileio.TBtoolsSequenceExtractor;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Access to the protein FASTA files of a genome.
 *
 * <p>Import writes two files: {@code <prefix>.proteins.fasta} with one representative
 * protein per gene and {@code <prefix>.all_proteins.fasta} with every transcript. Searching
 * the representative file is the default because a gene family is reported per gene; the
 * complete file is offered for genomes whose representative choice is disputed.</p>
 *
 * <p>If the requested file is missing the sequences are regenerated through the same TBtools
 * extractor the import uses, so a genome imported before the sequence step ran still works.</p>
 */
public final class SpeciesProteome {

    private static final Logger logger = Logger.getLogger(SpeciesProteome.class.getName());

    /** One selectable protein set. */
    public static final class ProteinSet {
        private final String label;
        private final boolean allTranscripts;
        private final File file;

        ProteinSet(String label, boolean allTranscripts, File file) {
            this.label = label;
            this.allTranscripts = allTranscripts;
            this.file = file;
        }

        public String getLabel() {
            return label;
        }

        public boolean isAllTranscripts() {
            return allTranscripts;
        }

        public File getFile() {
            return file;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private SpeciesProteome() {
    }

    public static File representativeFile(SpeciesInfo species) {
        return new File(species.getSequenceDir(), species.getSpeciesDirectoryName() + ".proteins.fasta");
    }

    public static File allProteinsFile(SpeciesInfo species) {
        return new File(species.getSequenceDir(),
            species.getSpeciesDirectoryName() + ".all_proteins.fasta");
    }

    /** Protein sets that exist on disk, representative first. */
    public static List<ProteinSet> availableSets(SpeciesInfo species) {
        List<ProteinSet> sets = new ArrayList<>();
        File representative = representativeFile(species);
        if (representative.isFile() && representative.length() > 0L) {
            sets.add(new ProteinSet("Representative proteins (one per gene)", false, representative));
        }
        File all = allProteinsFile(species);
        if (all.isFile() && all.length() > 0L) {
            sets.add(new ProteinSet("All proteins (every transcript)", true, all));
        }
        return sets;
    }

    /**
     * Returns the requested protein file, regenerating it when it is absent.
     * Requires the genome and annotation files for regeneration.
     */
    public static File resolve(SpeciesInfo species, boolean allTranscripts,
                              Consumer<String> progress) throws Exception {
        File target = allTranscripts ? allProteinsFile(species) : representativeFile(species);
        if (target.isFile() && target.length() > 0L) {
            return target;
        }
        File genome = species.getGenomeFile();
        File annotation = species.getAnnotationFile();
        if (genome == null || !genome.isFile()) {
            throw new IOException("The genome FASTA is missing, so protein sequences cannot be built.");
        }
        if (annotation == null || !annotation.isFile()) {
            throw new IOException("The annotation file is missing, so protein sequences cannot be built.");
        }
        if (progress != null) {
            progress.accept("Protein sequences are missing; extracting them from the annotation...");
        }
        TBtoolsSequenceExtractor.ExtractionResult extraction = allTranscripts
            ? TBtoolsSequenceExtractor.extractAllProteins(genome, annotation, target)
            : TBtoolsSequenceExtractor.extractRepresentativeProteins(genome, annotation, target, "LONGEST_CDS");
        if (!extraction.isSuccess() || !target.isFile() || target.length() == 0L) {
            throw new IOException("Failed to build protein sequences: " + extraction.getMessage());
        }
        logger.info("Rebuilt protein FASTA: " + target.getAbsolutePath());
        return target;
    }

    /** Number of records in a FASTA file. */
    public static int countSequences(File fastaFile) {
        if (fastaFile == null || !fastaFile.isFile()) {
            return 0;
        }
        int count = 0;
        try (BufferedReader reader = new BufferedReader(new FileReader(fastaFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(">")) {
                    count++;
                }
            }
        } catch (IOException ex) {
            logger.log(Level.WARNING, "Could not count sequences in " + fastaFile.getName(), ex);
        }
        return count;
    }

    /**
     * Writes the records whose identifiers are in {@code wantedIds}.
     *
     * <p>Matching is done on the normalised identifier, so a request for {@code lcv2_00144}
     * also finds a record stored as {@code lcv2_00144_protein}. Multiple FASTA files are
     * searched in order and a record found in an earlier file wins.</p>
     *
     * @return the identifiers that were not found in any of the files
     */
    public static Set<String> writeSubset(List<File> fastaFiles, Set<String> wantedIds,
                                          File target) throws IOException {
        Set<String> wanted = new LinkedHashSet<>();
        for (String id : wantedIds) {
            String normalized = SequenceIdNormalizer.stripCommonSuffix(id);
            if (!normalized.isEmpty()) {
                wanted.add(normalized);
            }
        }
        Set<String> found = new LinkedHashSet<>();
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(target))) {
            for (File fastaFile : fastaFiles) {
                if (fastaFile == null || !fastaFile.isFile() || wanted.isEmpty()) {
                    continue;
                }
                copyMatchingRecords(fastaFile, wanted, found, writer);
            }
        }
        Set<String> missing = new LinkedHashSet<>(wanted);
        missing.removeAll(found);
        return missing;
    }

    private static void copyMatchingRecords(File fastaFile, Set<String> wanted, Set<String> found,
                                            BufferedWriter writer) throws IOException {
        try (BufferedReader reader = new BufferedReader(new FileReader(fastaFile))) {
            String header = null;
            StringBuilder sequence = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(">")) {
                    writeRecord(header, sequence, wanted, found, writer);
                    header = line;
                    sequence.setLength(0);
                } else if (header != null) {
                    sequence.append(line.trim());
                }
            }
            writeRecord(header, sequence, wanted, found, writer);
        }
    }

    private static void writeRecord(String header, StringBuilder sequence, Set<String> wanted,
                                    Set<String> found, BufferedWriter writer) throws IOException {
        if (header == null) {
            return;
        }
        String id = SequenceIdNormalizer.primaryId(header);
        if (!wanted.contains(id) || found.contains(id)) {
            return;
        }
        String plainHeader = header.startsWith(">") ? header.substring(1).trim() : header.trim();
        int space = plainHeader.indexOf(' ');
        String displayId = space > 0 ? plainHeader.substring(0, space) : plainHeader;
        writer.write(">" + displayId);
        writer.newLine();
        String text = sequence.toString();
        for (int i = 0; i < text.length(); i += 60) {
            writer.write(text.substring(i, Math.min(i + 60, text.length())));
            writer.newLine();
        }
        found.add(id);
    }
}
