package simplegenomehub.genefamily.pfam;

import simplegenomehub.genefamily.identify.HmmDomtblParser;
import simplegenomehub.genefamily.model.HmmDomainHit;
import simplegenomehub.util.fileio.BundledToolLocator;
import simplegenomehub.util.fileio.BundledToolRunner;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Answers "which Pfam family are these sequences?" by searching a whole profile library.
 *
 * <p>{@code hmmsearch} accepts an HMM file holding many models, so a single call against
 * {@code Pfam-A.hmm} evaluates every family — the same question {@code hmmscan} answers, without
 * the pressed indexes that tool needs. Only the domain table is parsed, and the rows are grouped
 * per family, because the useful answer is "these seeds belong to PF04755", not a list of
 * thousands of individual domain hits.</p>
 */
public final class PfamLibraryScanner {

    private static final Logger logger = Logger.getLogger(PfamLibraryScanner.class.getName());

    /** One family that matched the query sequences. */
    public static final class FamilyHit {
        private final String accession;
        private final String name;
        private final double bestEvalue;
        private final double bestScore;
        private final int sequenceCount;
        private final int domainCount;

        FamilyHit(String accession, String name, double bestEvalue, double bestScore,
                  int sequenceCount, int domainCount) {
            this.accession = accession;
            this.name = name;
            this.bestEvalue = bestEvalue;
            this.bestScore = bestScore;
            this.sequenceCount = sequenceCount;
            this.domainCount = domainCount;
        }

        /** Pfam accession without the version suffix, e.g. {@code PF04755}. */
        public String getAccession() {
            return accession;
        }

        public String getName() {
            return name;
        }

        public double getBestEvalue() {
            return bestEvalue;
        }

        public double getBestScore() {
            return bestScore;
        }

        public int getSequenceCount() {
            return sequenceCount;
        }

        public int getDomainCount() {
            return domainCount;
        }

        public String getEvalueLabel() {
            if (Double.isNaN(bestEvalue)) {
                return "";
            }
            if (bestEvalue == 0.0) {
                return "0";
            }
            return String.format("%.2e", bestEvalue);
        }

        @Override
        public String toString() {
            return accession + "  " + name;
        }
    }

    /** Cancellation token that also stops the running search. */
    public static final class Control {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private volatile BundledToolRunner.Handle handle;

        public boolean isCancelled() {
            return cancelled.get();
        }

        public void cancel() {
            cancelled.set(true);
            BundledToolRunner.Handle current = handle;
            if (current != null) {
                current.cancel();
            }
        }

        void attach(BundledToolRunner.Handle value) {
            handle = value;
            if (value != null && cancelled.get()) {
                value.cancel();
            }
        }

        void clear() {
            handle = null;
        }
    }

    private PfamLibraryScanner() {
    }

    /**
     * Searches the whole library with the given sequences.
     *
     * <p>{@code -E 0.01} keeps genuinely weak matches visible while cutting the noise a full
     * library produces; results are ranked by the best E-value per family.</p>
     *
     * @param threads  CPU threads handed to hmmsearch
     * @param progress optional progress sink
     * @param control  optional cancellation token
     */
    public static List<FamilyHit> scan(File libraryFile, File queryFasta, File workDirectory,
                                       int threads, Consumer<String> progress, Control control)
            throws Exception {
        if (!PfamLibraryManager.isUsableLibrary(libraryFile)) {
            throw new IOException("The Pfam library is missing or not usable: "
                + (libraryFile == null ? "(null)" : libraryFile.getAbsolutePath()));
        }
        if (queryFasta == null || !queryFasta.isFile() || queryFasta.length() == 0L) {
            throw new IOException("No query sequences to scan.");
        }
        File executable = BundledToolLocator.findExecutable("hmmsearch");
        if (executable == null) {
            throw new IOException("hmmsearch was not found. Expected it under "
                + BundledToolLocator.describeSearchPath() + ".");
        }
        if (!workDirectory.isDirectory() && !workDirectory.mkdirs()) {
            throw new IOException("Could not create the scan directory: "
                + workDirectory.getAbsolutePath());
        }

        File domtbl = new File(workDirectory, "pfam-scan.domtbl");
        File log = new File(workDirectory, "pfam-scan.log");
        List<String> command = new ArrayList<>(Arrays.asList(
            executable.getAbsolutePath(),
            "--domtblout", domtbl.getAbsolutePath(),
            "-o", log.getAbsolutePath(),
            "--cpu", String.valueOf(Math.max(1, threads)),
            "-E", "0.01",
            libraryFile.getAbsolutePath(),
            queryFasta.getAbsolutePath()
        ));
        if (progress != null) {
            progress.accept("Scanning the Pfam library (this reads the whole library once)...");
        }
        if (control == null) {
            control = new Control();
        }
        try {
            BundledToolRunner.Result result = BundledToolRunner.run(command, workDirectory,
                executable.getParentFile(), 60L * 60L * 1000L, line -> {
                    if (progress != null && !line.trim().isEmpty()) {
                        progress.accept("[hmmsearch] " + line.trim());
                    }
                }, control::attach);
            if (!result.isSuccess()) {
                String detail = result.isTimedOut()
                    ? "the scan timed out"
                    : "exit code " + result.getExitCode() + ": " + result.lastMeaningfulLine();
                throw new IOException("Scanning the Pfam library failed (" + detail + ").\n"
                    + "Command: " + String.join(" ", command));
            }
        } finally {
            control.clear();
        }

        List<HmmDomainHit> hits = HmmDomtblParser.parse(domtbl);
        logger.info("Pfam library scan produced " + hits.size() + " domain rows");
        List<FamilyHit> families = groupByFamily(hits);
        if (progress != null) {
            progress.accept(families.isEmpty()
                ? "Nothing passed E <= 0.01; the seeds may not contain a Pfam domain."
                : families.size() + " candidate family(ies) found.");
        }
        return families;
    }

    /** Groups domain rows per family model, keeping the best score and the match counts. */
    private static List<FamilyHit> groupByFamily(List<HmmDomainHit> hits) {
        Map<String, Acc> byFamily = new LinkedHashMap<>();
        for (HmmDomainHit hit : hits) {
            String accession = normalizeAccession(hit.getQueryAccession());
            String key = accession.isEmpty() ? hit.getQueryName() : accession;
            if (key.isEmpty()) {
                continue;
            }
            Acc accumulator = byFamily.get(key);
            if (accumulator == null) {
                accumulator = new Acc(accession, hit.getQueryName());
                byFamily.put(key, accumulator);
            }
            accumulator.domains++;
            accumulator.sequences.add(hit.getTargetId());
            double evalue = hit.getFullEvalue();
            if (!Double.isNaN(evalue) && (Double.isNaN(accumulator.bestE)
                || evalue < accumulator.bestE)) {
                accumulator.bestE = evalue;
            }
            if (!Double.isNaN(hit.getFullScore()) && hit.getFullScore() > accumulator.bestScore) {
                accumulator.bestScore = hit.getFullScore();
            }
        }

        List<FamilyHit> families = new ArrayList<>(byFamily.size());
        for (Acc accumulator : byFamily.values()) {
            families.add(new FamilyHit(accumulator.accession, accumulator.name,
                accumulator.bestE, accumulator.bestScore, accumulator.sequences.size(),
                accumulator.domains));
        }
        families.sort((left, right) -> {
            int byEvalue = Double.compare(left.getBestEvalue(), right.getBestEvalue());
            if (byEvalue != 0) {
                return byEvalue;
            }
            int bySequences = Integer.compare(right.getSequenceCount(), left.getSequenceCount());
            if (bySequences != 0) {
                return bySequences;
            }
            return left.getAccession().compareTo(right.getAccession());
        });
        return families;
    }

    /** {@code PF04755.20} to {@code PF04755}; other accessions are returned trimmed. */
    public static String normalizeAccession(String accession) {
        if (accession == null) {
            return "";
        }
        String trimmed = accession.trim();
        if (trimmed.isEmpty() || "-".equals(trimmed)) {
            return "";
        }
        int dot = trimmed.indexOf('.');
        if (dot > 0) {
            trimmed = trimmed.substring(0, dot);
        }
        return trimmed;
    }

    private static final class Acc {
        private final String accession;
        private final String name;
        private final Set<String> sequences = new LinkedHashSet<>();
        private int domains;
        private double bestE = Double.NaN;
        private double bestScore = Double.NEGATIVE_INFINITY;

        private Acc(String accession, String name) {
            this.accession = accession;
            this.name = name == null ? "" : name;
        }
    }
}
