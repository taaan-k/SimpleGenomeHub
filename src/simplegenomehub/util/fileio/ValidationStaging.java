/*
 * Validation Staging
 */
package simplegenomehub.util.fileio;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Scratch directory used while an annotation is prepared for import.
 *
 * <p>Validation used to create the final species directory inside the data root
 * ({@code <root>/<name>.<version>/Annotation}) just to test a GFF. Cancelling or
 * failing validation then left that directory behind, and the startup scan treats
 * every directory under the data root as a species — users saw phantom genomes with
 * no FASTA. Staging now lives in the system temporary directory, so a cancelled or
 * failed import leaves the data root untouched.</p>
 *
 * <p>The directory name never contains a dot; that keeps it invisible to
 * {@code SpeciesManager#loadSpeciesData} even if a cleanup is interrupted and the
 * folder survives in a scanned location.</p>
 */
public final class ValidationStaging {

    private static final Logger logger = Logger.getLogger(ValidationStaging.class.getName());

    private static final int MAX_PREFIX_LENGTH = 48;

    private ValidationStaging() {
    }

    /** Creates an empty staging directory outside the data root. */
    public static File create(String speciesName, String version) throws IOException {
        String prefix = "sgh-import-" + sanitize(speciesName) + "-" + sanitize(version) + "-";
        if (prefix.length() > MAX_PREFIX_LENGTH) {
            prefix = prefix.substring(0, MAX_PREFIX_LENGTH);
        }
        File directory = Files.createTempDirectory(prefix).toFile();
        logger.fine("Created import staging directory: " + directory.getAbsolutePath());
        return directory;
    }

    /** Deletes a staging directory and everything inside it. Never throws. */
    public static void deleteQuietly(File directory) {
        if (directory == null || !directory.exists()) {
            return;
        }
        try (java.util.stream.Stream<Path> paths = Files.walk(directory.toPath())) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    logger.log(Level.FINE, "Could not delete staging entry " + path, e);
                }
            });
        } catch (IOException e) {
            logger.log(Level.FINE, "Could not walk the staging directory " + directory, e);
        }
        if (directory.exists()) {
            logger.warning("Import staging directory could not be fully removed: "
                + directory.getAbsolutePath());
        }
    }

    /** Keeps the generated folder name readable while avoiding illegal characters. */
    public static String sanitize(String value) {
        if (value == null) {
            return "species";
        }
        String cleaned = value.trim().replaceAll("[^A-Za-z0-9._-]", "_");
        return cleaned.isEmpty() ? "species" : cleaned;
    }
}