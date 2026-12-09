package simplegenomehub.regression;

import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.util.fileio.OutputDirectoryOpener;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Regression for "the extraction finishes but I cannot find the files".
 *
 * <p>Runs headless, so nothing is actually launched: the platform commands are
 * verified as argument lists, and the failure behaviour of the opener is checked to
 * stay non-fatal. The real window is opened by the GUI code that calls
 * {@link OutputDirectoryOpener#autoOpen(File)} after a finished run.</p>
 */
public final class OutputDirectoryAutoOpenRegression {

    private static int failures;

    private static void check(boolean condition, String message) {
        System.out.println((condition ? "PASS " : "FAIL ") + message);
        if (!condition) {
            failures++;
        }
    }

    private static File tmpFile(String name) throws IOException {
        Path dir = Files.createTempDirectory("sgh-open-");
        Path file = dir.resolve(name);
        Files.write(file, new byte[]{'>', '\n'});
        return file.toFile();
    }

    public static void main(String[] args) throws Exception {
        // --- Windows ------------------------------------------------------
        File win = tmpFile("A.thaliana.1.0_transcripts.fasta");
        List<String> winReveal = OutputDirectoryOpener.buildCommand(win, true, "Windows 11");
        check(winReveal.size() == 2 && winReveal.get(0).equals("explorer.exe"),
            "Windows uses explorer.exe");
        check(winReveal.get(1).equals("/select," + win.getAbsolutePath()),
            "Windows selects the produced file: " + winReveal.get(1));

        List<String> winOpen = OutputDirectoryOpener.buildCommand(win.getParentFile(), false, "Windows 11");
        check(winOpen.size() == 2 && winOpen.get(1).equals(win.getParentFile().getAbsolutePath()),
            "Windows opens the folder itself");

        // --- macOS --------------------------------------------------------
        List<String> macReveal = OutputDirectoryOpener.buildCommand(win, true, "Mac OS X");
        check(macReveal.equals(java.util.Arrays.asList("open", "-R", win.getAbsolutePath())),
            "macOS reveals with open -R");
        List<String> macOpen = OutputDirectoryOpener.buildCommand(win.getParentFile(), false, "Mac OS X");
        check(macOpen.equals(java.util.Arrays.asList("open", win.getParentFile().getAbsolutePath())),
            "macOS opens with open");

        // --- Linux --------------------------------------------------------
        List<String> linuxReveal = OutputDirectoryOpener.buildCommand(win, true, "Linux");
        check(linuxReveal.get(0).equals("xdg-open")
                && linuxReveal.get(1).equals(win.getParentFile().getAbsolutePath()),
            "Linux falls back to opening the parent folder (xdg-open cannot select)");
        List<String> linuxOpen = OutputDirectoryOpener.buildCommand(win.getParentFile(), false, "Linux");
        check(linuxOpen.equals(java.util.Arrays.asList("xdg-open", win.getParentFile().getAbsolutePath())),
            "Linux opens the folder with xdg-open");

        // --- paths with spaces / non-ASCII survive as one argument ---------
        File tricky = tmpFile("My results \u6d4b\u8bd5 2026.fasta");
        List<String> trickyCommand = OutputDirectoryOpener.buildCommand(tricky, true, "Windows 11");
        check(trickyCommand.size() == 2
                && trickyCommand.get(1).contains(" " + "\u6d4b\u8bd5")
                && trickyCommand.get(1).endsWith(".fasta"),
            "spaces and Chinese characters stay in one argument, no quoting needed");

        // --- preference ---------------------------------------------------
        SimpleGenomeHubConfig config = SimpleGenomeHubConfig.getInstance();
        String original = config.getProperty(OutputDirectoryOpener.AUTO_OPEN_PROPERTY);

        config.setProperty(OutputDirectoryOpener.AUTO_OPEN_PROPERTY, "");
        check(OutputDirectoryOpener.isAutoOpenEnabled(), "blank preference means enabled");

        config.setProperty(OutputDirectoryOpener.AUTO_OPEN_PROPERTY, "true");
        check(OutputDirectoryOpener.isAutoOpenEnabled(), "explicit true means enabled");

        config.setProperty(OutputDirectoryOpener.AUTO_OPEN_PROPERTY, "false");
        check(!OutputDirectoryOpener.isAutoOpenEnabled(), "false disables automatic opening");
        OutputDirectoryOpener.autoOpen(win);   // must be a silent no-op
        System.out.println("PASS disabled auto-open is a silent no-op");

        if (original == null) {
            config.setProperty(OutputDirectoryOpener.AUTO_OPEN_PROPERTY, "");
        } else {
            config.setProperty(OutputDirectoryOpener.AUTO_OPEN_PROPERTY, original);
        }

        // --- headless behaviour -------------------------------------------
        OutputDirectoryOpener.autoOpen(win);   // re-enabled: still must not throw
        System.out.println("PASS autoOpen never throws when no desktop is available");

        File missing = new File(tmpFile("seed.fasta").getParentFile(), "not-there-yet");
        boolean threwIo = false;
        try {
            OutputDirectoryOpener.openDirectory(missing);
        } catch (IOException expected) {
            threwIo = true;
        }
        check(missing.isDirectory(), "openDirectory creates a missing folder first");
        check(threwIo, "without a desktop the opener reports IOException instead of failing silently");

        boolean revealFailed = false;
        try {
            OutputDirectoryOpener.revealFile(new File(missing, "absent.fasta"));
        } catch (IOException expected) {
            revealFailed = true;
        }
        check(revealFailed, "revealing a missing file reports IOException");

        if (failures > 0) {
            throw new AssertionError(failures + " auto-open checks failed");
        }
        System.out.println("PASS auto-open: platform commands, path handling, preference and "
            + "non-fatal failures");
    }

    private OutputDirectoryAutoOpenRegression() {
    }
}