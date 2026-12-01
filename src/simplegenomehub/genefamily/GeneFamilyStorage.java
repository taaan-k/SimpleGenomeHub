package simplegenomehub.genefamily;

import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.model.SpeciesInfo;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Where the gene-family module puts files.
 *
 * <p>Two very different kinds of file are involved, and they live in different places on
 * purpose:</p>
 *
 * <ul>
 *   <li><b>Per-run working files</b> — the seed copies, the search tables, the candidate tables,
 *       the run metadata — go into a temporary workspace and are removed when the dialog closes.
 *       SimpleGenomeHub is a local database; writing a timestamped record of every exploratory
 *       run into the genome folder would only bloat it. Nothing reaches the database until the
 *       user explicitly saves a gene set.</li>
 *   <li><b>Shared derived resources</b> — downloaded Pfam models and the BLAST protein database —
 *       are cached once under the data root, because they are expensive to rebuild and are not
 *       per-run records.</li>
 * </ul>
 */
public final class GeneFamilyStorage {

    private static final Logger logger = Logger.getLogger(GeneFamilyStorage.class.getName());

    public static final String SEEDS_FOLDER = "seeds";
    public static final String RESOURCE_FOLDER = "_resources";
    public static final String PFAM_FOLDER = "pfam";
    public static final String WORKSPACE_ROOT = "SimpleGenomeHub-genefamily";

    private static final DateTimeFormatter RUN_ID_FORMAT =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final int MAX_FAMILY_NAME_LENGTH = 60;
    /** Workspaces left behind by a crash are pruned once they are this old. */
    private static final long WORKSPACE_MAX_AGE_DAYS = 3L;

    private GeneFamilyStorage() {
    }

    // ------------------------------------------------------------------ workspace

    /** Root of all temporary gene-family workspaces. */
    public static File workspaceRoot() {
        File root = new File(new File(System.getProperty("java.io.tmpdir", ".")), WORKSPACE_ROOT);
        if (!root.isDirectory()) {
            root.mkdirs();
            root.deleteOnExit();
        }
        return root;
    }

    /**
     * Makes sure a directory exists and that a file can be created inside it.
     *
     * <p>External tools fail with "File is not accessible" when they cannot create their output
     * file, which says nothing about why. Checking up front turns that into a message that names
     * the directory, its writability, the free space and the operating-system reason — and it
     * fails before a search spends minutes of CPU.</p>
     *
     * @param what human readable name of the directory, used in the error message
     */
    public static void ensureWritable(File directory, String what) throws IOException {
        if (directory == null) {
            throw new IOException("No " + what + " was specified.");
        }
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Could not create the " + what + ": "
                + directory.getAbsolutePath()
                + " (writable=" + directory.canWrite()
                + ", free space=" + describeFreeSpace(directory) + ")");
        }
        File probe = new File(directory, ".sgh-write-probe-" + System.nanoTime());
        try {
            java.io.OutputStream ignored = new java.io.FileOutputStream(probe);
            ignored.close();
        } catch (IOException ex) {
            throw new IOException("The " + what + " exists but no file can be created in it: "
                + directory.getAbsolutePath()
                + " (writable=" + directory.canWrite()
                + ", free space=" + describeFreeSpace(directory) + "). "
                + "A working folder on the same disk as the data folder avoids this: "
                + ex.getMessage(), ex);
        } finally {
            if (probe.exists() && !probe.delete()) {
                probe.deleteOnExit();
            }
        }
    }

    /** Free space of the volume a path lives on, for diagnostics. */
    public static String describeFreeSpace(File path) {
        if (path == null) {
            return "unknown";
        }
        File probe = path;
        while (probe != null && !probe.exists()) {
            probe = probe.getParentFile();
        }
        if (probe == null) {
            return "unknown";
        }
        long free = probe.getUsableSpace();
        if (free <= 0L) {
            return "unknown";
        }
        return Math.round(free / (1024.0 * 1024.0)) + " MB";
    }

    /**
     * Creates a fresh temporary workspace.
     *
     * <p>Old workspaces (a crash, or an OS that would not delete a locked file) are pruned first so
     * the temporary directory does not grow without bound.</p>
     *
     * @param label human-readable prefix, e.g. the Pfam accession
     */
    public static File newWorkspace(String label) {
        pruneOldWorkspaces();
        String safeLabel = sanitizeFamilyName(label);
        File workspace = new File(workspaceRoot(),
            LocalDateTime.now().format(RUN_ID_FORMAT) + "-" + safeLabel);
        if (!workspace.isDirectory() && !workspace.mkdirs()) {
            logger.warning("Could not create the gene-family workspace: "
                + workspace.getAbsolutePath());
        }
        workspace.deleteOnExit();
        return workspace;
    }

    /** Directory holding the resolved seed artefacts of one workspace. */
    public static File seedsDirectory(File workspace) {
        File directory = new File(workspace, SEEDS_FOLDER);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            logger.warning("Could not create the seeds directory: " + directory.getAbsolutePath());
        }
        return directory;
    }

    /** Creates the directory of one run inside a workspace. */
    public static File runDirectory(File workspace, String runId) {
        File directory = new File(workspace, "run-" + runId);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            logger.warning("Could not create the run directory: " + directory.getAbsolutePath());
        }
        directory.deleteOnExit();
        return directory;
    }

    /** Timestamped run identifier. */
    public static String newRunId() {
        return LocalDateTime.now().format(RUN_ID_FORMAT);
    }

    /** Removes a workspace and everything inside it. */
    public static boolean deleteWorkspace(File workspace) {
        if (workspace == null) {
            return false;
        }
        File root = workspaceRoot().getAbsoluteFile();
        File target = workspace.getAbsoluteFile();
        // Only ever delete inside the temporary workspace root.
        if (!target.getPath().startsWith(root.getPath())) {
            logger.warning("Refusing to delete outside the workspace root: " + target);
            return false;
        }
        return deleteRecursively(target);
    }

    private static void pruneOldWorkspaces() {
        File[] children = workspaceRoot().listFiles(File::isDirectory);
        if (children == null) {
            return;
        }
        long cutoff = System.currentTimeMillis() - WORKSPACE_MAX_AGE_DAYS * 24L * 60L * 60L * 1000L;
        for (File child : children) {
            if (child.lastModified() < cutoff) {
                deleteRecursively(child);
            }
        }
    }

    public static boolean deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return false;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        return file.delete();
    }

    // -------------------------------------------------------------------- caches

    /** Shared cache root for downloaded and derived resources. */
    public static File resourceDirectory() {
        File root = SimpleGenomeHubConfig.getInstance().getDataRootDir();
        if (root == null || !root.isDirectory()) {
            File home = SimpleGenomeHubConfig.getInstance().getHomeDir();
            root = home == null ? new File(System.getProperty("java.io.tmpdir", ".")) : home;
        }
        return new File(root, RESOURCE_FOLDER);
    }

    /** Cache directory of one Pfam entry, e.g. {@code _resources/pfam/PF04755}. */
    public static File pfamResourceDirectory(String accession) {
        return new File(new File(resourceDirectory(), PFAM_FOLDER), normalizeAccession(accession));
    }

    /**
     * Working directory for a genome's BLAST protein database.
     *
     * <p>BLAST+ splits its own command line on whitespace, so {@code makeblastdb} cannot be given
     * a path containing a space. The data root is validated to be free of spaces, but the genome
     * folder is named after the species ("Ananas comosus.GP.v1.0.0"), so the database is built
     * here instead and reused by every later run for that genome.</p>
     */
    public static File blastCacheDirectory(SpeciesInfo species) {
        String key = species == null ? "genome"
            : sanitizeFamilyName(species.getSpeciesDirectoryName());
        return new File(new File(resourceDirectory(), "blast"), key);
    }

    // ------------------------------------------------------------------ utilities

    /**
     * Normalises a Pfam accession to its unsuffixed upper-case form so
     * {@code pf04755}, {@code PF04755} and {@code PF04755.20} share one cache slot.
     */
    public static String normalizeAccession(String accession) {
        if (accession == null) {
            return "";
        }
        String trimmed = accession.trim().toUpperCase();
        int dot = trimmed.indexOf('.');
        if (dot > 0) {
            trimmed = trimmed.substring(0, dot);
        }
        return trimmed;
    }

    /**
     * Makes a label usable as a directory name: only ASCII letters, digits, dot, dash and
     * underscore survive, and the result is never empty.
     */
    public static String sanitizeFamilyName(String raw) {
        if (raw == null) {
            return "Family";
        }
        String trimmed = raw.trim();
        StringBuilder builder = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean keep = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.';
            builder.append(keep ? c : '_');
        }
        String cleaned = builder.toString();
        while (cleaned.contains("__")) {
            cleaned = cleaned.replace("__", "_");
        }
        cleaned = cleaned.replaceAll("^[._-]+", "").replaceAll("[._-]+$", "");
        if (cleaned.isEmpty()) {
            return "Family";
        }
        if (cleaned.length() > MAX_FAMILY_NAME_LENGTH) {
            cleaned = cleaned.substring(0, MAX_FAMILY_NAME_LENGTH);
        }
        return cleaned;
    }

    /** Best-effort cleanup used by the dialog when it closes. */
    public static void discardQuietly(File workspace) {
        try {
            deleteWorkspace(workspace);
        } catch (RuntimeException ex) {
            logger.log(Level.FINE, "Could not remove the workspace " + workspace, ex);
        }
    }
}
