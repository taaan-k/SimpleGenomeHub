/*
 * Output Directory Opener
 */
package simplegenomehub.util.fileio;

import simplegenomehub.config.SimpleGenomeHubConfig;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Opens a result folder (or reveals a single result file) in the system file manager.
 *
 * <p>Extraction and export runs used to end with nothing but a message box, so users
 * had to navigate to the output directory by hand. Every run that writes files now
 * reveals them automatically.</p>
 *
 * <p>Implementation notes:</p>
 * <ul>
 *   <li>{@code Desktop.open} can only open directories; revealing the produced file
 *       needs the platform shell ({@code explorer /select}, {@code open -R},
 *       {@code xdg-open}), so the command is built per platform.</li>
 *   <li>Commands are passed as an argument list, never as a shell string, so paths with
 *       spaces or non-ASCII characters need no quoting.</li>
 *   <li>The launched process is not waited for. On Windows {@code explorer.exe} exits
 *       with code 1 even when it succeeds, so the exit code carries no meaning.</li>
 *   <li>Everything is optional: a failure to open a folder must never turn a successful
 *       run into an error dialog, so {@link #autoOpen(File)} only logs.</li>
 * </ul>
 */
public final class OutputDirectoryOpener {

    private static final Logger logger = Logger.getLogger(OutputDirectoryOpener.class.getName());

    /**
     * When set to {@code false}, runs no longer open their output folder automatically.
     * Missing or blank means enabled, which is the requested default.
     */
    public static final String AUTO_OPEN_PROPERTY = "ui.openOutputAfterRun";

    private OutputDirectoryOpener() {
    }

    /** True unless the user disabled automatic opening in the configuration file. */
    public static boolean isAutoOpenEnabled() {
        try {
            String value = SimpleGenomeHubConfig.getInstance().getProperty(AUTO_OPEN_PROPERTY);
            if (value == null || value.trim().isEmpty()) {
                return true;
            }
            return Boolean.parseBoolean(value.trim());
        } catch (Throwable ignored) {
            // A broken configuration must not suppress the feature silently.
            return true;
        }
    }

    /**
     * Opens the folder of a produced result, honouring {@link #AUTO_OPEN_PROPERTY}.
     * Never throws: this runs after a successful extraction and must stay unobtrusive.
     */
    public static void autoOpen(File produced) {
        if (produced == null || !isAutoOpenEnabled()) {
            return;
        }
        try {
            if (produced.isFile()) {
                revealFile(produced);
            } else {
                openDirectory(produced);
            }
        } catch (Exception e) {
            logger.log(Level.FINE, "Could not open the output location automatically", e);
        }
    }

    /**
     * Opens a directory in the system file manager, creating it when necessary.
     *
     * @throws IOException when no file manager could be launched
     */
    public static void openDirectory(File directory) throws IOException {
        if (directory == null) {
            throw new IOException("No directory to open");
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Cannot create directory: " + directory.getAbsolutePath());
        }
        launch(directory, false);
    }

    /**
     * Opens the containing folder of a file and selects the file itself where the
     * platform supports it.
     *
     * @throws IOException when the file is gone or no file manager could be launched
     */
    public static void revealFile(File file) throws IOException {
        if (file == null || !file.exists()) {
            throw new IOException("Result file not found: "
                + (file == null ? "null" : file.getAbsolutePath()));
        }
        launch(file, true);
    }

    private static void launch(File target, boolean reveal) throws IOException {
        if (GraphicsEnvironment.isHeadless()) {
            throw new IOException("This environment has no desktop to open a window in");
        }

        List<String> command = buildCommand(target, reveal, System.getProperty("os.name", ""));
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.start();
            return;
        } catch (IOException launchFailure) {
            // Shell unavailable (rare on Windows, common in minimal Linux images):
            // fall back to Desktop.open for directories only, since opening a file
            // through Desktop would start an editor instead of revealing it.
            File fallback = reveal ? target.getParentFile() : target;
            if (fallback != null && openWithDesktop(fallback)) {
                return;
            }
            throw launchFailure;
        }
    }

    private static boolean openWithDesktop(File directory) {
        try {
            if (!Desktop.isDesktopSupported()) {
                return false;
            }
            Desktop desktop = Desktop.getDesktop();
            if (!desktop.isSupported(Desktop.Action.OPEN)) {
                return false;
            }
            desktop.open(directory);
            return true;
        } catch (Exception e) {
            // Desktop is optional: an unsupported action surfaces as an exception too.
            logger.log(Level.FINE, "Desktop.open failed for " + directory, e);
            return false;
        }
    }

    /**
     * Builds the platform command. Visible for tests so the shape can be verified on
     * any host without launching a real file manager.
     *
     * @param reveal true to select the file, false to open the folder
     * @param osName value of {@code os.name}
     */
    public static List<String> buildCommand(File target, boolean reveal, String osName) {
        String path = target.getAbsolutePath();
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);

        if (os.contains("win")) {
            // explorer.exe accepts "/select,<path>" as a single argument.
            return reveal
                ? Arrays.asList("explorer.exe", "/select," + path)
                : Arrays.asList("explorer.exe", path);
        }
        if (os.contains("mac")) {
            return reveal
                ? Arrays.asList("open", "-R", path)
                : Arrays.asList("open", path);
        }

        // Linux and other Unix: xdg-open cannot select a file, so open its folder.
        File directory = reveal ? target.getParentFile() : target;
        String directoryPath = directory == null ? path : directory.getAbsolutePath();
        List<String> command = new ArrayList<>();
        command.add("xdg-open");
        command.add(directoryPath);
        return command;
    }
}