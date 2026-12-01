package simplegenomehub.util.fileio;

import biocjava.bioIO.FastX.Fasta;
import biocjava.bioIO.FastX.FastaIndex.MakeFastaIndex;
import biocjava.bioIO.FastX.FastaIndex.SeqExtracterAccordingFAindex;
import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.model.SpeciesInfo;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Opens a TBtools {@link SeqExtracterAccordingFAindex} for a species genome.
 * <p>
 * The primary (standardized) genome is tried first: its own {@code .fai} is enough for
 * TBtools as long as the FASTA uses regular line widths and LF endings. Only when that
 * index cannot be opened, or a small self-test shows that extracted bases do not match
 * the FASTA, a TBtools-formatted copy ({@code genome.TBtools.fa} + {@code .fai}) is built
 * in the user's cache directory. The copy is never written into {@code Sequence/}.
 * <p>
 * The self-test matters because TBtools can silently return shifted bases when an index
 * does not match the FASTA; it does not necessarily throw. A failed self-test is therefore
 * treated exactly like an exception.
 */
public final class TbToolsFastaProvider implements AutoCloseable {

    private static final Logger logger = Logger.getLogger(TbToolsFastaProvider.class.getName());

    /** Enough bases to cross at least one 60-column line boundary. */
    private static final int SELF_TEST_BASES = 120;

    public interface FallbackListener {
        default void fallbackStarted(File primaryGenome) {
        }

        default void fallbackFinished() {
        }
    }

    private final SeqExtracterAccordingFAindex extractor;
    private final File genomeFile;
    private final boolean fallback;

    private TbToolsFastaProvider(SeqExtracterAccordingFAindex extractor, File genomeFile, boolean fallback) {
        this.extractor = extractor;
        this.genomeFile = genomeFile;
        this.fallback = fallback;
    }

    /**
     * Opens the best available genome source for TBtools region extraction.
     *
     * @param listener optional callbacks used by the UI to show that the fallback copy is
     *                 being built; called from the calling thread
     */
    public static TbToolsFastaProvider open(SpeciesInfo species, FallbackListener listener) throws IOException {
        File primary = findPrimaryGenome(species);
        if (primary == null || !primary.isFile()) {
            throw new IOException("Genome FASTA not found for "
                + (species == null ? "this species" : species.getSpeciesDirectoryName()));
        }

        File primaryIndex = new File(primary.getAbsolutePath() + ".fai");
        if (!FastaIndexBuilder.ensureIndex(primary)) {
            logger.warning("Could not build the primary FASTA index: " + primary.getAbsolutePath());
        }

        SeqExtracterAccordingFAindex primaryExtractor = null;
        boolean primaryUsable = false;
        try {
            primaryExtractor = openExtractor(primary, primaryIndex);
            primaryUsable = selfTest(primaryExtractor, primary);
            if (!primaryUsable) {
                logger.warning("Primary genome index self-test failed: " + primary.getAbsolutePath());
            }
        } catch (Exception e) {
            logger.log(Level.WARNING,
                "Primary genome index could not be opened: " + primary.getAbsolutePath(), e);
        }

        if (primaryUsable) {
            return new TbToolsFastaProvider(primaryExtractor, primary, false);
        }
        closeQuietly(primaryExtractor);

        notifyFallbackStarted(listener, primary);
        try {
            File fallbackGenome = buildFallbackGenome(primary);
            SeqExtracterAccordingFAindex fallbackExtractor = null;
            try {
                fallbackExtractor = openExtractor(fallbackGenome,
                    new File(fallbackGenome.getAbsolutePath() + ".fai"));
                if (!selfTest(fallbackExtractor, fallbackGenome)) {
                    throw new IOException("The TBtools-compatible genome copy failed its self-test: "
                        + fallbackGenome.getAbsolutePath());
                }
                return new TbToolsFastaProvider(fallbackExtractor, fallbackGenome, true);
            } catch (Exception e) {
                closeQuietly(fallbackExtractor);
                if (e instanceof IOException) {
                    throw (IOException) e;
                }
                throw new IOException("Could not open the TBtools-compatible genome copy: " + e.getMessage(), e);
            }
        } finally {
            notifyFallbackFinished(listener);
        }
    }

    /**
     * Selects the real genome FASTA and deliberately ignores TBtools copies and derived
     * sequence files that happen to end in {@code .fa}/{@code .fasta}/{@code .fas}.
     */
    public static File findPrimaryGenome(SpeciesInfo species) {
        if (species == null || species.getSequenceDir() == null) {
            return null;
        }

        File sequenceDir = species.getSequenceDir();
        File[] candidates = sequenceDir.listFiles((dir, name) -> isFasta(name) && !isDerived(name));
        if (candidates == null || candidates.length == 0) {
            return null;
        }

        Arrays.sort(candidates, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));

        String expectedPrefix = species.getSpeciesDirectoryName() + ".genome.";
        String expectedLower = expectedPrefix.toLowerCase(Locale.ROOT);

        for (File candidate : candidates) {
            if (candidate.getName().toLowerCase(Locale.ROOT).startsWith(expectedLower)) {
                return candidate;
            }
        }
        for (File candidate : candidates) {
            if (candidate.getName().toLowerCase(Locale.ROOT).contains(".genome.")) {
                return candidate;
            }
        }
        return candidates[0];
    }

    public Fasta getOneFastaSubSeq(String chrId, long startPos, long endPos) throws Exception {
        return extractor.getOneFastaSubSeq(chrId, startPos, endPos);
    }

    public Fasta getOneFastaSubSeq(String geneId, String chrId, long startPos, long endPos)
            throws Exception {
        return extractor.getOneFastaSubSeq(geneId, chrId, startPos, endPos);
    }

    public File getGenomeFile() {
        return genomeFile;
    }

    public boolean isUsingFallback() {
        return fallback;
    }

    @Override
    public void close() {
        closeQuietly(extractor);
    }

    private static boolean isFasta(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".fa") || lower.endsWith(".fasta") || lower.endsWith(".fas");
    }

    private static boolean isDerived(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains(".tbtools.")
            || lower.contains(".transcripts.")
            || lower.contains(".cds.")
            || lower.contains(".proteins.")
            || lower.contains(".all_");
    }

    private static SeqExtracterAccordingFAindex openExtractor(File genome, File index) throws IOException {
        SeqExtracterAccordingFAindex extractor = new SeqExtracterAccordingFAindex();
        try {
            extractor.initialize(genome, index);
            extractor.setZeroStart(false); // Use 1-based positioning
            return extractor;
        } catch (IOException | RuntimeException e) {
            closeQuietly(extractor);
            throw e;
        }
    }

    /**
     * Compares the first bases read directly from the FASTA with what the index-based
     * extractor returns. This catches stale indexes, CRLF offset errors and irregular line
     * widths that TBtools would otherwise read silently as shifted sequence.
     */
    private static boolean selfTest(SeqExtracterAccordingFAindex extractor, File genome) {
        try {
            FirstBases first = readFirstBases(genome, SELF_TEST_BASES);
            if (first == null || first.bases.isEmpty()) {
                return false;
            }
            Fasta extracted = extractor.getOneFastaSubSeq(first.id, 1, first.bases.length());
            if (extracted == null || extracted.getSeq() == null) {
                return false;
            }
            String actual = extracted.getSeq().replaceAll("\\s+", "");
            return actual.equals(first.bases);
        } catch (Exception e) {
            logger.log(Level.FINE, "Genome index self-test failed for " + genome.getAbsolutePath(), e);
            return false;
        }
    }

    private static FirstBases readFirstBases(File genome, int limit) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(genome), StandardCharsets.UTF_8))) {
            String header = null;
            String line;
            boolean firstLine = true;
            while ((line = reader.readLine()) != null) {
                if (firstLine && line.startsWith("\uFEFF")) {
                    line = line.substring(1);
                }
                firstLine = false;
                if (line.startsWith(">")) {
                    header = line;
                    break;
                }
            }
            if (header == null || header.length() <= 1) {
                return null;
            }

            String id = header.substring(1).split("\\s+")[0];
            if (id.isEmpty()) {
                return null;
            }

            StringBuilder bases = new StringBuilder();
            while (bases.length() < limit && (line = reader.readLine()) != null) {
                if (line.startsWith(">")) {
                    break;
                }
                String sequenceLine = line.trim();
                if (sequenceLine.isEmpty()) {
                    continue;
                }
                int needed = limit - bases.length();
                bases.append(sequenceLine, 0, Math.min(needed, sequenceLine.length()));
            }
            return bases.length() == 0 ? null : new FirstBases(id, bases.toString());
        }
    }

    private static File buildFallbackGenome(File primary) throws IOException {
        File cacheDir = resolveCacheDir(primary);
        File fallbackGenome = new File(cacheDir, "genome.TBtools.fa");
        File fallbackIndex = new File(fallbackGenome.getAbsolutePath() + ".fai");
        File completeMarker = new File(cacheDir, ".complete");

        if (completeMarker.isFile()
                && fallbackGenome.isFile() && fallbackGenome.length() > 0
                && fallbackIndex.isFile() && fallbackIndex.length() > 0) {
            return fallbackGenome;
        }

        deleteQuietly(completeMarker);
        deleteQuietly(fallbackIndex);
        deleteQuietly(fallbackGenome);

        try {
            MakeFastaIndex.FormatBigFastaFileAndMakeIndex(primary, 60, fallbackGenome);
            if (!fallbackGenome.isFile() || fallbackGenome.length() == 0
                    || !fallbackIndex.isFile() || fallbackIndex.length() == 0) {
                throw new IOException("TBtools did not produce a complete FASTA/index pair.");
            }
            Files.write(completeMarker.toPath(), new byte[0]);
            logger.info("Created TBtools-compatible genome cache: " + fallbackGenome.getAbsolutePath());
            return fallbackGenome;
        } catch (IOException | RuntimeException e) {
            deleteQuietly(completeMarker);
            deleteQuietly(fallbackIndex);
            deleteQuietly(fallbackGenome);
            throw e;
        }
    }

    private static File resolveCacheDir(File primary) throws IOException {
        String cacheKey = cacheKey(primary);
        String tempRoot = System.getProperty("java.io.tmpdir", ".");

        File base;
        try {
            File home = SimpleGenomeHubConfig.getInstance().getHomeDir();
            base = new File(home != null ? home : new File(tempRoot), "cache" + File.separator + "tbtools");
        } catch (RuntimeException e) {
            base = new File(tempRoot, "SimpleGenomeHub" + File.separator + "cache" + File.separator + "tbtools");
        }

        File directory = new File(base, cacheKey);
        if (directory.isDirectory() || directory.mkdirs()) {
            return directory;
        }

        File tempBase = new File(tempRoot,
            "SimpleGenomeHub" + File.separator + "cache" + File.separator + "tbtools");
        directory = new File(tempBase, cacheKey);
        if (directory.isDirectory() || directory.mkdirs()) {
            return directory;
        }
        throw new IOException("Could not create the TBtools cache directory: " + directory.getAbsolutePath());
    }

    private static String cacheKey(File primary) {
        File sequenceDir = primary.getParentFile();
        File speciesDir = sequenceDir == null ? null : sequenceDir.getParentFile();
        String speciesName = speciesDir != null
            ? speciesDir.getName()
            : (sequenceDir != null ? sequenceDir.getName() : "genome");
        String key = speciesName + "_" + primary.length() + "_" + primary.lastModified()
            + "_" + Integer.toHexString(primary.getAbsolutePath().hashCode());
        return key.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static void notifyFallbackStarted(FallbackListener listener, File primary) {
        if (listener == null) {
            return;
        }
        try {
            listener.fallbackStarted(primary);
        } catch (RuntimeException e) {
            logger.log(Level.FINE, "Fallback listener failed to start", e);
        }
    }

    private static void notifyFallbackFinished(FallbackListener listener) {
        if (listener == null) {
            return;
        }
        try {
            listener.fallbackFinished();
        } catch (RuntimeException e) {
            logger.log(Level.FINE, "Fallback listener failed to finish", e);
        }
    }

    private static void closeQuietly(SeqExtracterAccordingFAindex extractor) {
        if (extractor == null) {
            return;
        }
        try {
            extractor.close();
        } catch (IOException e) {
            logger.log(Level.FINE, "Failed to close the genome extractor", e);
        }
    }

    private static void deleteQuietly(File file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException e) {
            logger.log(Level.FINE, "Could not delete " + file.getAbsolutePath(), e);
        }
    }

    private static final class FirstBases {
        private final String id;
        private final String bases;

        private FirstBases(String id, String bases) {
            this.id = id;
            this.bases = bases;
        }
    }
}
