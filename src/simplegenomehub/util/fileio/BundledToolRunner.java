package simplegenomehub.util.fileio;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs one bundled command-line tool and captures its output.
 *
 * <p>Extracted from the tree-building code in {@code BlastResultsPanel} so every
 * gene-family step executes external tools the same way:</p>
 *
 * <ul>
 *   <li>the working directory is explicit, so temporary files land next to the result;</li>
 *   <li>the tool's own directory is prepended to {@code PATH}, which the cygwin-built
 *       binaries ({@code meme}, {@code mast}, {@code MCScanX}) need to find their DLLs;</li>
 *   <li>stderr is merged into stdout so a failing tool reports one readable transcript;</li>
 *   <li>output is drained on a separate thread, otherwise a chatty tool fills the pipe
 *       and blocks;</li>
 *   <li>the run can be cancelled and is bounded by a timeout.</li>
 * </ul>
 */
public final class BundledToolRunner {

    /** Receives output lines while the tool is still running. */
    public interface LineSink {
        void accept(String line);
    }

    /**
     * Receives the running handle so a caller can cancel a long search from another thread.
     * Called with the handle right after the process starts.
     */
    public interface HandleSink {
        void accept(Handle handle);
    }

    /** Outcome of one tool invocation. */
    public static final class Result {
        private final int exitCode;
        private final String output;
        private final long elapsedMillis;
        private final boolean timedOut;
        private final boolean cancelled;

        Result(int exitCode, String output, long elapsedMillis, boolean timedOut, boolean cancelled) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
            this.elapsedMillis = elapsedMillis;
            this.timedOut = timedOut;
            this.cancelled = cancelled;
        }

        public int getExitCode() {
            return exitCode;
        }

        public String getOutput() {
            return output;
        }

        public long getElapsedMillis() {
            return elapsedMillis;
        }

        public boolean isTimedOut() {
            return timedOut;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        public boolean isSuccess() {
            return !timedOut && !cancelled && exitCode == 0;
        }

        /** Last non-blank line of the output, useful for one-line error messages. */
        public String lastMeaningfulLine() {
            String[] lines = output.split("\\r?\\n");
            for (int i = lines.length - 1; i >= 0; i--) {
                String line = lines[i].trim();
                if (!line.isEmpty()) {
                    return line;
                }
            }
            return "";
        }
    }

    /** Handle for a tool that is still running. */
    public static final class Handle {
        private final Process process;
        private final StringBuilder output;
        private final Thread collector;
        private final long startedAt;
        private volatile boolean cancelled;

        Handle(Process process, StringBuilder output, Thread collector, long startedAt) {
            this.process = process;
            this.output = output;
            this.collector = collector;
            this.startedAt = startedAt;
        }

        public void cancel() {
            cancelled = true;
            try {
                process.destroyForcibly();
            } catch (RuntimeException ignored) {
                // A process that already exited needs no termination.
            }
        }

        public boolean isCancelled() {
            return cancelled;
        }

        /** Waits for completion; on timeout the process is destroyed and the result says so. */
        public Result await(long timeoutMillis) throws InterruptedException {
            boolean finished = process.waitFor(Math.max(1L, timeoutMillis), TimeUnit.MILLISECONDS);
            if (!finished) {
                cancel();
                // Give the OS a moment to reap the process so the exit code is meaningful.
                process.waitFor(5, TimeUnit.SECONDS);
            }
            joinCollector();
            long elapsed = System.currentTimeMillis() - startedAt;
            int exitCode = finished ? process.exitValue() : -1;
            String text;
            synchronized (output) {
                text = output.toString();
            }
            return new Result(exitCode, text, elapsed, !finished, cancelled);
        }

        private void joinCollector() {
            try {
                collector.join(10_000L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private BundledToolRunner() {
    }

    /** Starts the command; {@code pathDirectory} may be {@code null}. */
    public static Handle start(List<String> command, File workingDirectory, File pathDirectory,
                               LineSink sink) throws IOException {
        if (command == null || command.isEmpty()) {
            throw new IOException("No command was specified.");
        }
        ProcessBuilder builder = new ProcessBuilder(new ArrayList<>(command));
        if (workingDirectory != null) {
            workingDirectory.mkdirs();
            builder.directory(workingDirectory);
        }
        builder.redirectErrorStream(true);
        if (pathDirectory != null) {
            prependToPath(builder.environment(), pathDirectory);
        }
        Process process = builder.start();

        StringBuilder output = new StringBuilder();
        Thread collector = new Thread(() -> drain(process, output, sink), "sgh-tool-output");
        collector.setDaemon(true);
        collector.start();
        return new Handle(process, output, collector, System.currentTimeMillis());
    }

    /** Convenience wrapper for short, non-cancellable calls (version probes, small probes). */
    public static Result run(List<String> command, File workingDirectory, File pathDirectory,
                            long timeoutMillis, LineSink sink) throws IOException, InterruptedException {
        return run(command, workingDirectory, pathDirectory, timeoutMillis, sink, null);
    }

    /** Same as above; {@code handleSink} receives the handle so the run can be cancelled. */
    public static Result run(List<String> command, File workingDirectory, File pathDirectory,
                            long timeoutMillis, LineSink sink, HandleSink handleSink)
            throws IOException, InterruptedException {
        Handle handle = start(command, workingDirectory, pathDirectory, sink);
        if (handleSink != null) {
            handleSink.accept(handle);
        }
        return handle.await(timeoutMillis);
    }

    private static void drain(Process process, StringBuilder output, LineSink sink) {
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                synchronized (output) {
                    output.append(line).append('\n');
                }
                if (sink != null) {
                    sink.accept(line);
                }
            }
        } catch (IOException ex) {
            synchronized (output) {
                output.append("Failed to read tool output: ").append(ex.getMessage()).append('\n');
            }
        }
    }

    /**
     * Prepends {@code directory} to the PATH variable. Windows keeps the variable under
     * {@code Path}, so the existing key is reused instead of adding a second one.
     */
    private static void prependToPath(Map<String, String> environment, File directory) {
        String directoryPath = directory.getAbsolutePath();
        String key = null;
        for (String candidate : environment.keySet()) {
            if (candidate.equalsIgnoreCase("PATH")) {
                key = candidate;
                break;
            }
        }
        if (key == null) {
            environment.put("PATH", directoryPath);
            return;
        }
        String current = environment.get(key);
        if (current == null || current.trim().isEmpty()) {
            environment.put(key, directoryPath);
            return;
        }
        if (current.toLowerCase().contains(directoryPath.toLowerCase())) {
            return;
        }
        environment.put(key, directoryPath + File.pathSeparator + current);
    }
}
