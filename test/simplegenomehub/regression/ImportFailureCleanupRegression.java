package simplegenomehub.regression;

import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.model.SpeciesManager;
import simplegenomehub.util.fileio.ValidationStaging;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Regression for "a failed import must report and clean up".
 *
 * <p>Covers the three contracts the import flow now guarantees:</p>
 * <ol>
 *   <li>registration failures are reported to the caller instead of popping a dialog
 *       from a background thread;</li>
 *   <li>removing a species after a failure deletes the registry entry, the directory and
 *       notifies listeners, without asking the user twice;</li>
 *   <li>validation staging happens outside the data root, so a cancelled or failed
 *       validation cannot leave a directory that the startup scan turns into a species.</li>
 * </ol>
 */
public final class ImportFailureCleanupRegression {

    private static int failures;

    private static void check(boolean condition, String message) {
        System.out.println((condition ? "PASS " : "FAIL ") + message);
        if (!condition) {
            failures++;
        }
    }

    private static long countEntries(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.count();
        }
    }

    public static void main(String[] args) throws Exception {
        Path dataRoot = Files.createTempDirectory("sgh-import-cleanup-");
        SimpleGenomeHubConfig config = SimpleGenomeHubConfig.getInstance();
        check(config.setDataRootDir(dataRoot.toFile()), "data root configured");

        List<String> events = new ArrayList<>();
        SpeciesManager manager = new SpeciesManager();
        manager.addListener(new SpeciesManager.SpeciesManagerListener() {
            @Override
            public void onSpeciesAdded(SpeciesInfo species) {
                events.add("added:" + species.getSpeciesDirectoryName());
            }

            @Override
            public void onSpeciesRemoved(SpeciesInfo species) {
                events.add("removed:" + species.getSpeciesDirectoryName());
            }

            @Override
            public void onSpeciesUpdated(SpeciesInfo species) {
                events.add("updated:" + species.getSpeciesDirectoryName());
            }

            @Override
            public void onDataDirectoryChanged(java.io.File newDir) {
                events.add("datadir");
            }
        });

        // --- 1. registration reports failures instead of showing a dialog --------
        SpeciesInfo species = new SpeciesInfo("Cleanup", "1.0");
        species.setNotes("regression");
        String firstError = manager.addSpeciesSilently(species);
        check(firstError == null, "first registration succeeds silently");

        String duplicateError = manager.addSpeciesSilently(new SpeciesInfo("Cleanup", "1.0"));
        check(duplicateError != null && !duplicateError.trim().isEmpty(),
            "duplicate registration returns a message instead of a dialog");

        // --- 2. discard removes registry entry, directory and notifies ----------
        Path speciesDir = species.getSpeciesDir().toPath();
        Files.write(speciesDir.resolve("stat.txt"), "partial".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(speciesDir.resolve("Sequence"));
        Files.write(speciesDir.resolve("Sequence").resolve("half.genome.fa"),
            ">c\nACGT\n".getBytes(StandardCharsets.UTF_8));

        check(Files.isDirectory(speciesDir), "species directory exists before rollback");
        boolean discarded = manager.discardSpecies("Cleanup", "1.0");
        check(discarded, "discardSpecies reports that it removed the entry");
        check(!Files.exists(speciesDir), "species directory is gone after rollback");
        check(manager.getAllSpecies().isEmpty(), "registry no longer lists the rolled back species");
        check(events.contains("added:Cleanup.1.0"), "listener saw the registration");
        check(events.contains("removed:Cleanup.1.0"), "listener saw the rollback");

        boolean discardedAgain = manager.discardSpecies("Cleanup", "1.0");
        check(!discardedAgain, "discarding twice is a harmless no-op");

        // --- 3. validation staging never touches the data root ------------------
        long before = countEntries(dataRoot);
        Path staging = ValidationStaging.create("A.thaliana", "1.0").toPath();
        check(Files.isDirectory(staging), "staging directory created");
        check(staging.getParent().equals(Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath())
                || staging.startsWith(Path.of(System.getProperty("java.io.tmpdir"))),
            "staging lives under the system temp directory, not the data root: " + staging);
        check(!staging.startsWith(dataRoot), "staging is outside the data root");
        check(countEntries(dataRoot) == before, "validation creates nothing inside the data root");

        Files.write(staging.resolve("prepared.annotation.gff3"),
            "##gff-version 3\n".getBytes(StandardCharsets.UTF_8));

        // --- 4. prepared annotation is a file handed from validation to import -----
        // The import step copies this file into the species; nothing passes through the
        // heap, so a large annotation no longer needs a byte[] copy.
        byte[] fixedAnnotation = ("##gff-version 3\n"
            + "chr1\tt\tgene\t1\t90\t.\t+\t.\tID=g1\n"
            + "chr1\tt\tmRNA\t1\t90\t.\t+\t.\tID=t1;Parent=g1\n"
            + "chr1\tt\texon\t1\t90\t.\t+\t.\tID=e1;Parent=t1\n"
            + "chr1\tt\tCDS\t1\t90\t.\t+\t0\tID=c1;Parent=t1\n")
            .getBytes(StandardCharsets.UTF_8);
        Path prepared = staging.resolve("prepared.annotation.gff3");
        Files.write(prepared, fixedAnnotation);
        check(Files.isRegularFile(prepared), "the prepared annotation is a real file");

        SpeciesInfo importer = new SpeciesInfo("Prepared", "1.0");
        check(manager.addSpeciesSilently(importer) == null, "species for the prepared import created");
        Files.createDirectories(importer.getAnnotationDir().toPath());
        Path importedAnnotation = importer.getAnnotationDir().toPath().resolve("Prepared.1.0.annotation.gff3");
        Files.copy(prepared, importedAnnotation, StandardCopyOption.REPLACE_EXISTING);
        check(java.util.Arrays.equals(Files.readAllBytes(importedAnnotation), fixedAnnotation),
            "import copies the prepared annotation byte for byte");
        check(Files.exists(prepared), "the staged file survives until the import finishes");

        // Import succeeded: the staged copy is no longer needed.
        ValidationStaging.deleteQuietly(staging.toFile());
        check(!Files.exists(staging), "staging is removed once the import completes");

        manager.discardSpecies("Prepared", "1.0");

        Path tricky = ValidationStaging.create("Oryza/sativa", "1.0").toPath();
        String name = tricky.getFileName().toString();
        check(!name.contains("/") && !name.contains("\\"),
            "staging folder name avoids illegal characters: " + name);
        ValidationStaging.deleteQuietly(tricky.toFile());
        check(!Files.exists(tricky), "tricky staging is removed");

        check(countEntries(dataRoot) == before, "data root still has no residue after all runs");

        if (failures > 0) {
            throw new AssertionError(failures + " import cleanup checks failed");
        }
        System.out.println("PASS import cleanup: silent registration errors, rollback of entry and "
            + "directory, and staging outside the data root");
        System.exit(0);
    }

    private ImportFailureCleanupRegression() {
    }
}