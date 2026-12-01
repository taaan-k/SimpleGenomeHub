package simplegenomehub.genefamily.identify;

import simplegenomehub.genefamily.GeneFamilyStorage;
import simplegenomehub.genefamily.model.IdentificationRequest;
import simplegenomehub.util.fileio.BundledToolLocator;
import simplegenomehub.util.fileio.BundledToolRunner;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Runs the bundled {@code hmmsearch} against the genome's protein sequences.
 *
 * <p>Pfam models carry their own curated thresholds, and HMMER can apply them directly with
 * {@code --cut_tc}. That is the default; when a model has no cut-offs, or when the installed
 * HMMER does not accept the option, the search is repeated with an explicit E-value and the
 * caller is told which mode actually ran.</p>
 */
public final class HmmSearchRunner {

    private static final Logger logger = Logger.getLogger(HmmSearchRunner.class.getName());
    private static final long TIMEOUT_MILLIS = 120L * 60L * 1000L;

    /** Files and facts about one completed search. */
    public static final class Outcome {
        private final File domtblFile;
        private final File logFile;
        private final String commandLine;
        private final boolean usedModelCutoffs;
        private final long elapsedMillis;
        private final List<String> messages;

        Outcome(File domtblFile, File logFile, String commandLine, boolean usedModelCutoffs,
                long elapsedMillis, List<String> messages) {
            this.domtblFile = domtblFile;
            this.logFile = logFile;
            this.commandLine = commandLine;
            this.usedModelCutoffs = usedModelCutoffs;
            this.elapsedMillis = elapsedMillis;
            this.messages = messages == null ? new ArrayList<>() : new ArrayList<>(messages);
        }

        public File getDomtblFile() {
            return domtblFile;
        }

        public File getLogFile() {
            return logFile;
        }

        public String getCommandLine() {
            return commandLine;
        }

        public boolean isUsedModelCutoffs() {
            return usedModelCutoffs;
        }

        public String getCutoffDescription() {
            return usedModelCutoffs ? "--cut_tc (GA/TC from the model)" : "explicit E-value";
        }

        public long getElapsedMillis() {
            return elapsedMillis;
        }

        public List<String> getMessages() {
            return messages;
        }
    }

    private HmmSearchRunner() {
    }

    public static Outcome run(File hmmFile, File proteinFile, File workDirectory,
                              IdentificationRequest request, Consumer<String> progress)
            throws Exception {
        return run(hmmFile, proteinFile, workDirectory, request, progress, null);
    }

    public static Outcome run(File hmmFile, File proteinFile, File workDirectory,
                              IdentificationRequest request, Consumer<String> progress,
                              BundledToolRunner.HandleSink handleSink) throws Exception {
        if (hmmFile == null || !hmmFile.isFile()) {
            throw new IOException("The profile HMM is missing.");
        }
        if (proteinFile == null || !proteinFile.isFile()) {
            throw new IOException("The protein FASTA to search is missing.");
        }
        File executable = BundledToolLocator.findExecutable("hmmsearch");
        if (executable == null) {
            throw new IOException("hmmsearch was not found. Expected it under "
                + BundledToolLocator.describeSearchPath() + ".");
        }
        GeneFamilyStorage.ensureWritable(workDirectory, "HMMER output directory");

        File domtblFile = new File(workDirectory, "hmmsearch.domtbl");
        File logFile = new File(workDirectory, "hmmsearch.out");
        boolean useModelCutoffs = request.getCutoffMode() == IdentificationRequest.CutoffMode.HMM_CUTOFFS;
        List<String> messages = new ArrayList<>();

        BundledToolRunner.Result result = execute(executable, hmmFile, proteinFile, domtblFile,
            logFile, request, useModelCutoffs, progress, handleSink);

        if (!result.isSuccess() && useModelCutoffs) {
            // Most likely the installed HMMER predates --cut_tc; fall back to an E-value.
            String output = result.getOutput().toLowerCase();
            boolean optionProblem = output.contains("unrecognized") || output.contains("unknown option")
                || output.contains("invalid option") || output.contains("cut_tc");
            if (optionProblem || !domtblFile.isFile() || domtblFile.length() == 0L) {
                messages.add("This HMMER build rejected --cut_tc; retried with E <= "
                    + request.getHmmEvalue() + ".");
                useModelCutoffs = false;
                result = execute(executable, hmmFile, proteinFile, domtblFile, logFile, request,
                    false, progress, handleSink);
            }
        }

        if (!result.isSuccess()) {
            String detail = result.isTimedOut()
                ? "the search timed out"
                : "exit code " + result.getExitCode() + ": " + result.lastMeaningfulLine();
            throw new IOException("hmmsearch failed (" + detail + "). Log: "
                + logFile.getAbsolutePath());
        }
        if (!domtblFile.isFile()) {
            throw new IOException("hmmsearch reported success but produced no domain table. Log: "
                + logFile.getAbsolutePath());
        }

        logger.info("hmmsearch finished in " + result.getElapsedMillis() + " ms");
        String commandLine = buildCommandString(executable, hmmFile, proteinFile, domtblFile,
            logFile, request, useModelCutoffs);
        return new Outcome(domtblFile, logFile, commandLine, useModelCutoffs,
            result.getElapsedMillis(), messages);
    }

    private static BundledToolRunner.Result execute(File executable, File hmmFile, File proteinFile,
                                                    File domtblFile, File logFile,
                                                    IdentificationRequest request,
                                                    boolean useModelCutoffs,
                                                    Consumer<String> progress,
                                                    BundledToolRunner.HandleSink handleSink)
            throws Exception {
        List<String> command = buildCommand(executable, hmmFile, proteinFile, domtblFile, logFile,
            request, useModelCutoffs);
        if (progress != null) {
            progress.accept("Running hmmsearch ("
                + (useModelCutoffs ? "cut_tc" : "E " + request.getHmmEvalue()) + ")...");
        }
        // hmmsearch writes its human-readable report to stdout; -o sends it to the log file.
        return BundledToolRunner.run(command, domtblFile.getParentFile(), executable.getParentFile(),
            TIMEOUT_MILLIS, line -> {
                if (progress != null && !line.trim().isEmpty()) {
                    progress.accept("[hmmsearch] " + line.trim());
                }
            }, handleSink);
    }

    private static List<String> buildCommand(File executable, File hmmFile, File proteinFile,
                                             File domtblFile, File logFile,
                                             IdentificationRequest request,
                                             boolean useModelCutoffs) {
        List<String> command = new ArrayList<>(Arrays.asList(
            executable.getAbsolutePath(),
            "--domtblout", domtblFile.getAbsolutePath(),
            "-o", logFile.getAbsolutePath(),
            "--cpu", String.valueOf(request.getThreads())
        ));
        if (useModelCutoffs) {
            command.add("--cut_tc");
        } else {
            command.add("-E");
            command.add(formatEvalue(request.getHmmEvalue()));
        }
        command.add(hmmFile.getAbsolutePath());
        command.add(proteinFile.getAbsolutePath());
        return command;
    }

    private static String buildCommandString(File executable, File hmmFile, File proteinFile,
                                             File domtblFile, File logFile,
                                             IdentificationRequest request,
                                             boolean useModelCutoffs) {
        return String.join(" ", buildCommand(executable, hmmFile, proteinFile, domtblFile, logFile,
            request, useModelCutoffs));
    }

    static String formatEvalue(double value) {
        if (value >= 1e-3) {
            return String.valueOf(value);
        }
        return String.format("%.1e", value);
    }
}
