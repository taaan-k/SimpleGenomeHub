package simplegenomehub.genefamily.identify;

import simplegenomehub.genefamily.GeneFamilyStorage;
import simplegenomehub.genefamily.model.BlastpHit;
import simplegenomehub.util.fileio.BundledToolLocator;
import simplegenomehub.util.fileio.BundledToolRunner;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Runs the bundled {@code blastp} with the seed proteins as query and the genome's protein
 * database as subject, then parses the tabular result.
 *
 * <p>Query coverage is derived from {@code qstart}/{@code qend} against {@code qlen} instead
 * of asking BLAST for the pre-computed {@code qcovs} column, because that column only exists
 * in newer BLAST+ builds. The chosen column set has been stable for a decade.</p>
 */
public final class BlastpRunner {

    private static final Logger logger = Logger.getLogger(BlastpRunner.class.getName());
    private static final long TIMEOUT_MILLIS = 120L * 60L * 1000L;
    private static final String OUT_FORMAT =
        "6 qseqid sseqid pident length mismatch gapopen qstart qend sstart send evalue bitscore qlen slen";

    /** Result table plus the facts needed for the run metadata. */
    public static final class Outcome {
        private final File table;
        private final String commandLine;
        private final List<BlastpHit> hits;
        private final long elapsedMillis;

        Outcome(File table, String commandLine, List<BlastpHit> hits, long elapsedMillis) {
            this.table = table;
            this.commandLine = commandLine;
            this.hits = hits;
            this.elapsedMillis = elapsedMillis;
        }

        public File getTable() {
            return table;
        }

        public String getCommandLine() {
            return commandLine;
        }

        public List<BlastpHit> getHits() {
            return hits;
        }

        public long getElapsedMillis() {
            return elapsedMillis;
        }
    }

    private BlastpRunner() {
    }

    public static Outcome run(File queryFasta, File databaseBasePath, File workDirectory,
                              int threads, double evalue, int maxTargets,
                              Consumer<String> progress) throws Exception {
        return run(queryFasta, databaseBasePath, workDirectory, threads, evalue, maxTargets,
            progress, null);
    }

    public static Outcome run(File queryFasta, File databaseBasePath, File workDirectory,
                              int threads, double evalue, int maxTargets,
                              Consumer<String> progress,
                              BundledToolRunner.HandleSink handleSink) throws Exception {
        if (queryFasta == null || !queryFasta.isFile()) {
            throw new IOException("The seed protein FASTA is missing.");
        }
        if (databaseBasePath == null) {
            throw new IOException("The protein BLAST database is missing.");
        }
        File executable = BundledToolLocator.findExecutable("blastp");
        if (executable == null) {
            throw new IOException("blastp was not found. Expected it under "
                + BundledToolLocator.describeSearchPath() + ".");
        }
        GeneFamilyStorage.ensureWritable(workDirectory, "BLASTP output directory");

        File table = new File(workDirectory, "blastp.tsv");

        // BLAST+ splits the -db value on whitespace (it accepts a list of databases), so an
        // absolute database path breaks as soon as any folder name contains a space — which is
        // the normal case here, because the species folder is "Ananas comosus.GP.v1.0.0".
        // The workaround is the one the main BLAST module uses: run the tool inside the database
        // directory and pass the bare database name.
        File databaseDirectory = databaseBasePath.getAbsoluteFile().getParentFile();
        String databaseName = databaseBasePath.getName();
        if (databaseDirectory == null || !databaseDirectory.isDirectory()) {
            throw new IOException("The protein BLAST database is not a directory entry: "
                + databaseBasePath.getAbsolutePath());
        }

        List<String> command = buildCommand(executable, queryFasta, databaseName,
            table.getAbsolutePath(), threads, evalue, maxTargets);
        if (progress != null) {
            progress.accept("Running blastp against " + databaseName + "...");
        }
        BundledToolRunner.Result result = execute(command, databaseDirectory, executable, progress,
            handleSink);
        String usedCommand = String.join(" ", command);

        if (!result.isSuccess()) {
            throw new IOException("blastp failed (" + describeFailure(result) + ").\n"
                + "Command: " + usedCommand
                + "\nWorking directory: " + databaseDirectory.getAbsolutePath()
                + "\nFree space: " + GeneFamilyStorage.describeFreeSpace(workDirectory)
                + (reportsOutputAccessProblem(result)
                    ? "\nThe tool could not create its result table at " + table.getAbsolutePath()
                        + ". That is a permission problem, not a data problem: whichever account "
                        + "runs SimpleGenomeHub must be allowed to create files in that folder."
                    : ""));
        }
        if (!table.isFile()) {
            throw new IOException("blastp reported success but produced no result table.");
        }
        List<BlastpHit> hits = parse(table);
        logger.info("blastp produced " + hits.size() + " hits in " + result.getElapsedMillis() + " ms");
        return new Outcome(table, usedCommand, hits, result.getElapsedMillis());
    }

    /** Builds the argv list; the database always goes in as a bare name relative to the cwd. */
    private static List<String> buildCommand(File executable, File queryFasta, String databaseName,
                                             String outputPath, int threads, double evalue,
                                             int maxTargets) {
        return new ArrayList<>(Arrays.asList(
            executable.getAbsolutePath(),
            "-query", queryFasta.getAbsolutePath(),
            "-db", databaseName,
            "-out", outputPath,
            "-outfmt", OUT_FORMAT,
            "-evalue", HmmSearchRunner.formatEvalue(evalue),
            "-max_target_seqs", String.valueOf(maxTargets),
            "-num_threads", String.valueOf(Math.max(1, threads))
        ));
    }

    private static BundledToolRunner.Result execute(List<String> command, File databaseDirectory,
                                                    File executable, Consumer<String> progress,
                                                    BundledToolRunner.HandleSink handleSink)
            throws Exception {
        return BundledToolRunner.run(command, databaseDirectory, executable.getParentFile(),
            TIMEOUT_MILLIS, line -> {
                if (progress != null && !line.trim().isEmpty()) {
                    progress.accept("[blastp] " + line.trim());
                }
            }, handleSink);
    }

    /** True when BLAST could not create its output file, as opposed to failing on the data. */
    private static boolean reportsOutputAccessProblem(BundledToolRunner.Result result) {
        if (result.isCancelled() || result.isTimedOut()) {
            return false;
        }
        String output = result.getOutput().toLowerCase();
        return output.contains("not accessible") || output.contains("cannot open")
            || output.contains("failed to open") || output.contains("permission denied");
    }

    private static String describeFailure(BundledToolRunner.Result result) {
        return result.isTimedOut()
            ? "the search timed out"
            : "exit code " + result.getExitCode() + ": " + result.lastMeaningfulLine();
    }

    public static List<BlastpHit> parse(File table) throws IOException {
        List<BlastpHit> hits = new ArrayList<>();
        if (table == null || !table.isFile()) {
            return hits;
        }
        int skipped = 0;
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(table), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                String[] columns = line.split("\t");
                if (columns.length < 12) {
                    skipped++;
                    continue;
                }
                try {
                    hits.add(new BlastpHit(
                        columns[0],
                        columns[1],
                        parseDouble(columns[2]),
                        parseInt(columns[3]),
                        parseInt(columns[4]),
                        parseInt(columns[5]),
                        parseInt(columns[6]),
                        parseInt(columns[7]),
                        parseInt(columns[8]),
                        parseInt(columns[9]),
                        parseDouble(columns[10]),
                        parseDouble(columns[11]),
                        columns.length > 12 ? parseInt(columns[12]) : 0,
                        columns.length > 13 ? parseInt(columns[13]) : 0
                    ));
                } catch (RuntimeException ex) {
                    skipped++;
                }
            }
        }
        if (skipped > 0) {
            logger.log(Level.FINE, "Skipped " + skipped + " malformed blastp rows");
        }
        return hits;
    }

    /** Base name of the protein database the family module builds and reuses. */
    public static final String DATABASE_BASE_NAME = "protein";

    /**
     * Builds (or refreshes) the shared protein database for one genome.
     *
     * <p>{@code makeblastdb} re-splits its own command line on whitespace, so both {@code -in} and
     * {@code -out} have to be bare names resolved against a working directory that contains no
     * space. The genome folder is named after the species ({@code Ananas comosus.GP.v1.0.0}), so
     * the database lives in the space-free resource cache instead and is reused by later runs.</p>
     *
     * @param cacheDirectory space-free directory that holds the FASTA copy and the database
     */
    public static File buildDatabase(File proteinFasta, String databaseName, File cacheDirectory,
                                     Consumer<String> progress) throws Exception {
        File executable = BundledToolLocator.findExecutable("makeblastdb");
        if (executable == null) {
            throw new IOException("makeblastdb was not found. Expected it under "
                + BundledToolLocator.describeSearchPath() + ".");
        }
        if (proteinFasta == null || !proteinFasta.isFile()) {
            throw new IOException("The protein FASTA to index is missing: "
                + (proteinFasta == null ? "(null)" : proteinFasta.getAbsolutePath()));
        }
        if (cacheDirectory.getAbsolutePath().matches(".*\\s.*")) {
            throw new IOException("The BLAST database directory must not contain spaces, but is:\n"
                + cacheDirectory.getAbsolutePath()
                + "\nBLAST tools split their own command line on whitespace. Point the data "
                + "folder at a path without spaces.");
        }
        if (!cacheDirectory.isDirectory() && !cacheDirectory.mkdirs()) {
            throw new IOException("Could not create the database directory: "
                + cacheDirectory.getAbsolutePath());
        }

        String name = databaseName == null || databaseName.trim().isEmpty()
            ? DATABASE_BASE_NAME : databaseName.trim();
        File sourceCopy = new File(cacheDirectory, name + ".source.fa");
        java.nio.file.Files.copy(proteinFasta.toPath(), sourceCopy.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        List<String> command = new ArrayList<>(Arrays.asList(
            executable.getAbsolutePath(),
            "-in", sourceCopy.getName(),
            "-dbtype", "prot",
            "-out", name,
            "-parse_seqids"
        ));
        if (progress != null) {
            progress.accept("Building the protein BLAST database (first run for this genome)...");
        }
        BundledToolRunner.Result result = BundledToolRunner.run(command, cacheDirectory,
            executable.getParentFile(), TIMEOUT_MILLIS, line -> {
                if (progress != null && !line.trim().isEmpty()) {
                    progress.accept("[makeblastdb] " + line.trim());
                }
            });
        if (!result.isSuccess()) {
            String detail = result.isTimedOut()
                ? "timed out"
                : "exit code " + result.getExitCode() + ": " + result.lastMeaningfulLine();
            throw new IOException("makeblastdb failed (" + detail + ").\n"
                + "Command: " + String.join(" ", command)
                + "\nWorking directory: " + cacheDirectory.getAbsolutePath());
        }
        File base = new File(cacheDirectory, name);
        if (!new File(cacheDirectory, name + ".pin").isFile()) {
            throw new IOException("makeblastdb reported success but produced no .pin file in "
                + cacheDirectory.getAbsolutePath());
        }
        return base;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static double parseDouble(String value) {
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }
}
