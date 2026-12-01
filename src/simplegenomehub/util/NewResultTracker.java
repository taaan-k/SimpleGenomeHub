package simplegenomehub.util;

import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.util.fileio.AtomicFiles;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps track of which result files the user has already opened from the species tree.
 * <p>
 * A result is "new" when its fingerprint (modification time and size, or a summary of a
 * result folder) differs from the last fingerprint the user acknowledged by clicking the
 * node. The acknowledged fingerprints are stored in
 * {@code ~/.SimpleGenomeHub/new-results.dat}; the first time the file is absent, all
 * existing results are treated as already read so an upgrade does not turn the whole tree
 * red.
 * <p>
 * The tracker is deliberately independent of Swing. The tree collects the current result
 * paths, calls {@link #refresh(Collection)}, and asks {@link #isNew(File)} while painting.
 */
public final class NewResultTracker {

    private static final Logger logger = Logger.getLogger(NewResultTracker.class.getName());
    private static final String STATE_FILE_NAME = "new-results.dat";
    private static final String HEADER = "# SimpleGenomeHub new-result state v1";

    private final File stateFile;
    private final Map<String, String> seenFingerprints = new HashMap<>();
    private final Set<String> currentNewKeys = new HashSet<>();
    private boolean baselineDone;
    private boolean dirty;

    private NewResultTracker(File stateFile) {
        this.stateFile = stateFile;
        load();
    }

    /** Tracker for the current user, stored next to the application configuration. */
    public static NewResultTracker forCurrentUser() {
        File home = null;
        try {
            home = SimpleGenomeHubConfig.getInstance().getHomeDir();
        } catch (RuntimeException e) {
            logger.log(Level.FINE, "Could not resolve the configuration directory", e);
        }
        if (home == null) {
            home = new File(System.getProperty("user.home", "."), ".SimpleGenomeHub");
        }
        return new NewResultTracker(new File(home, STATE_FILE_NAME));
    }

    /** Visible for tests. */
    public static NewResultTracker forStateFile(File stateFile) {
        return new NewResultTracker(stateFile);
    }

    /**
     * Compares the current result paths with the acknowledged fingerprints.
     *
     * @param results all result files/folders currently shown by the tree
     */
    public synchronized void refresh(Collection<File> results) {
        Map<String, String> current = new LinkedHashMap<>();
        if (results != null) {
            for (File result : results) {
                if (result == null) {
                    continue;
                }
                String key = keyOf(result);
                if (!current.containsKey(key)) {
                    current.put(key, fingerprint(result));
                }
            }
        }

        currentNewKeys.clear();

        if (!baselineDone) {
            // First run after the feature was introduced: everything that already exists is
            // considered read. Only files created after this baseline become "new".
            seenFingerprints.clear();
            seenFingerprints.putAll(current);
            baselineDone = true;
            dirty = true;
        } else {
            for (Map.Entry<String, String> entry : current.entrySet()) {
                String previous = seenFingerprints.get(entry.getKey());
                if (previous == null || !previous.equals(entry.getValue())) {
                    currentNewKeys.add(entry.getKey());
                }
            }
            if (seenFingerprints.keySet().retainAll(current.keySet())) {
                dirty = true;
            }
        }

        if (dirty) {
            save();
        }
    }

    public synchronized boolean isNew(File result) {
        return result != null && currentNewKeys.contains(keyOf(result));
    }

    /** Marks one result as read using its current fingerprint. */
    public synchronized void markSeen(File result) {
        if (result == null) {
            return;
        }
        String key = keyOf(result);
        seenFingerprints.put(key, fingerprint(result));
        currentNewKeys.remove(key);
        dirty = true;
        save();
    }

    public synchronized void markAllSeen(Collection<File> results) {
        if (results == null) {
            return;
        }
        for (File result : results) {
            if (result != null) {
                seenFingerprints.put(keyOf(result), fingerprint(result));
            }
        }
        currentNewKeys.clear();
        dirty = true;
        save();
    }

    /** Visible for tests. */
    public synchronized Set<String> getCurrentNewKeys() {
        return new HashSet<>(currentNewKeys);
    }

    /** Visible for tests. */
    public synchronized File getStateFile() {
        return stateFile;
    }

    private void load() {
        if (stateFile == null || !stateFile.isFile()) {
            baselineDone = false;
            return;
        }
        try {
            List<String> lines = Files.readAllLines(stateFile.toPath(), StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line == null || line.trim().isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int tab = line.indexOf('\t');
                if (tab <= 0 || tab >= line.length() - 1) {
                    continue;
                }
                String encodedPath = line.substring(0, tab);
                String fingerprint = line.substring(tab + 1);
                try {
                    String path = new String(Base64.getUrlDecoder().decode(encodedPath), StandardCharsets.UTF_8);
                    seenFingerprints.put(path, fingerprint);
                } catch (IllegalArgumentException e) {
                    logger.log(Level.FINE, "Ignoring malformed new-result entry", e);
                }
            }
            baselineDone = true;
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not read the new-result state; treating all current results as read", e);
            seenFingerprints.clear();
            baselineDone = false;
        }
    }

    private void save() {
        dirty = false;
        if (stateFile == null) {
            return;
        }
        try {
            List<String> keys = new ArrayList<>(seenFingerprints.keySet());
            Collections.sort(keys);
            AtomicFiles.write(stateFile.toPath(), writer -> {
                writer.write(HEADER);
                writer.write("\n");
                for (String key : keys) {
                    String encoded = Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(key.getBytes(StandardCharsets.UTF_8));
                    writer.write(encoded);
                    writer.write('\t');
                    writer.write(seenFingerprints.get(key));
                    writer.write('\n');
                }
            });
        } catch (IOException e) {
            dirty = true;
            logger.log(Level.WARNING, "Could not save the new-result state: " + stateFile.getAbsolutePath(), e);
        }
    }

    private static String keyOf(File file) {
        String path = file.getAbsoluteFile().toPath().normalize().toString();
        if (isWindows()) {
            path = path.toLowerCase(Locale.ROOT);
        }
        return path;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /**
     * File: mtime + size. Folder: a bounded recursive summary, so a completed FST or
     * GenomeAnalysis run is detected even when the folder itself is not touched.
     */
    private static String fingerprint(File file) {
        if (file == null || !file.exists()) {
            return "missing";
        }
        if (file.isFile()) {
            return "f:" + file.lastModified() + ":" + file.length();
        }
        if (!file.isDirectory()) {
            return "other:" + file.lastModified();
        }

        long newest = file.lastModified();
        long count = 0;
        long size = 0;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                count++;
                size += child.length();
                newest = Math.max(newest, child.lastModified());
            }
        }
        return "d:" + newest + ":" + count + ":" + size;
    }
}
