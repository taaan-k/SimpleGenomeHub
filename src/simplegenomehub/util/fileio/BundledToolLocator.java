package simplegenomehub.util.fileio;

import simplegenomehub.config.ApplicationLayout;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Locates the command-line tools shipped under {@code bin/tools/<platform>/}.
 *
 * <p>The same search order used by the BLAST and tree-building code is applied: the
 * application home first, then the process working directory, so a checkout that is
 * launched from its own folder still finds the bundled binaries.</p>
 */
public final class BundledToolLocator {

    private BundledToolLocator() {
    }

    /** Returns the first executable matching one of {@code baseNames}, or {@code null}. */
    public static File findExecutable(String... baseNames) {
        if (baseNames == null || baseNames.length == 0) {
            return null;
        }
        for (File directory : searchDirectories()) {
            for (String baseName : baseNames) {
                if (baseName == null || baseName.trim().isEmpty()) {
                    continue;
                }
                File executable = ApplicationLayout.resolveExecutable(directory, baseName.trim());
                if (executable != null && executable.isFile()) {
                    return executable;
                }
            }
        }
        return null;
    }

    public static boolean isAvailable(String... baseNames) {
        return findExecutable(baseNames) != null;
    }

    /**
     * Directory holding the bundled binaries. Resolved from the location of {@code blastp}
     * because every platform package ships it; returns {@code null} when nothing is found.
     */
    public static File findToolsDirectory() {
        File probe = findExecutable("blastp", "blastn", "hmmsearch", "makeblastdb");
        return probe == null ? null : probe.getParentFile();
    }

    /** Directories that are searched, in priority order. */
    public static List<File> searchDirectories() {
        List<File> directories = new ArrayList<>();
        File appHome = ApplicationLayout.getAppHomeDirectory();
        for (File directory : ApplicationLayout.getToolSearchDirectories(appHome)) {
            addUnique(directories, directory);
        }
        String userDir = System.getProperty("user.dir", ".");
        File userDirFile = new File(userDir).getAbsoluteFile();
        if (!userDirFile.getAbsolutePath().equalsIgnoreCase(appHome.getAbsolutePath())) {
            for (File directory : ApplicationLayout.getToolSearchDirectories(userDirFile)) {
                addUnique(directories, directory);
            }
        }
        return directories;
    }

    /** One-line description used by the readiness panel and by error messages. */
    public static String describeSearchPath() {
        List<File> directories = searchDirectories();
        if (directories.isEmpty()) {
            return "(no bundled tool directory found)";
        }
        StringBuilder builder = new StringBuilder();
        for (File directory : directories) {
            if (builder.length() > 0) {
                builder.append("; ");
            }
            builder.append(directory.getAbsolutePath());
        }
        return builder.toString();
    }

    private static void addUnique(List<File> directories, File directory) {
        if (directory == null || !directory.isDirectory()) {
            return;
        }
        String candidate = directory.getAbsolutePath();
        for (File existing : directories) {
            if (existing.getAbsolutePath().equalsIgnoreCase(candidate)) {
                return;
            }
        }
        directories.add(directory);
    }
}
