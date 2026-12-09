package simplegenomehub.regression;

import simplegenomehub.config.SimpleGenomeHubConfig;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.model.SpeciesManager;
import simplegenomehub.util.fileio.FastaIndexBuilder;
import simplegenomehub.util.fileio.TBtoolsSequenceExtractor;
import simplegenomehub.util.fileio.ValidationStaging;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * End-to-end regression for the unified import path: GXF Fix always runs first, then the
 * classic steps (copy genome, copy fixed annotation, build index, build the six caches).
 *
 * <p>No size-based branching is involved. The prepared annotation is a file, so a large
 * annotation never has to be held in memory as a byte array. The embedded {@code ##FASTA}
 * case is covered because GXF Fix strips that section, after which validation and
 * extraction must work.</p>
 */
public final class PreparedAnnotationImportRegression {

    private static int failures;

    private static void check(boolean condition, String message) {
        System.out.println((condition ? "PASS " : "FAIL ") + message);
        if (!condition) {
            failures++;
        }
    }

    private static int countRecords(File file) {
        if (file == null || !file.isFile()) {
            return -1;
        }
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.FileReader(file))) {
            int count = 0;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(">")) {
                    count++;
                }
            }
            return count;
        } catch (java.io.IOException e) {
            return -2;
        }
    }

    public static void main(String[] args) throws Exception {
        Path fixtures = Path.of(System.getProperty("legacy.fixtures", "test/fixtures/legacy-cds"))
            .toAbsolutePath();
        Path dataRoot = Files.createTempDirectory("sgh-prepared-import-");
        SimpleGenomeHubConfig.getInstance().setDataRootDir(dataRoot.toFile());
        SpeciesManager manager = new SpeciesManager();

        // --- 1. validation: copy to staging, always run GXF Fix ------------------
        Path stagingDir = ValidationStaging.create("Sim", "1.0").toPath();
        Path prepared = stagingDir.resolve("prepared.annotation.gff3");
        String fixtureAnnotation = Files.readString(fixtures.resolve("annotation.gff3"),
            StandardCharsets.UTF_8);
        // A self-contained GFF3 also carries the genome sequence at the end.
        String embedded = fixtureAnnotation
            + "##FASTA\n"
            + ">pSingleChr\nGACTGCATGAAACCCGGGTTTTAACAGTAC\n"
            + ">mSingleChr\nCAGTGCTTAAAACCCGGGTTTCATGTCAGT\n"
            + ">pMultiChr\nATGAAACCCCGTACGGGTTTTAAACCGTTAG\n"
            + ">mMultiChr\nTTAAAACCCCGTACGGGTTTCATACCGTTAG\n";
        Files.writeString(prepared, embedded, StandardCharsets.UTF_8);
        check(Files.readString(prepared, StandardCharsets.UTF_8).contains("##FASTA"),
            "input annotation carries an embedded ##FASTA section");

        TBtoolsSequenceExtractor.ExtractionResult fix =
            TBtoolsSequenceExtractor.fixAnnotationFileInPlace(prepared.toFile());
        check(fix.isSuccess(), "GXF Fix succeeds on the staged copy");
        String fixed = Files.readString(prepared, StandardCharsets.UTF_8);
        check(!fixed.contains("##FASTA"), "GXF Fix removes the embedded ##FASTA section");
        check(fixed.contains("\tCDS\t"), "feature rows survive the fix");
        check(fix.getOutputFile() != null && fix.getOutputFile().endsWith(prepared.getFileName().toString()),
            "fix reports the staged file it rewrote");

        // --- 2. import: classic steps on the prepared file ----------------------
        SpeciesInfo species = new SpeciesInfo("Sim", "1.0");
        check(manager.addSpeciesSilently(species) == null, "species registered");

        String prefix = species.getSpeciesDirectoryName();
        Path genomeTarget = species.getSequenceDir().toPath().resolve(prefix + ".genome.fa");
        Files.copy(fixtures.resolve("genome.fa"), genomeTarget, StandardCopyOption.REPLACE_EXISTING);
        Path annotationTarget = species.getAnnotationDir().toPath().resolve(prefix + ".annotation.gff3");
        Files.copy(prepared, annotationTarget, StandardCopyOption.REPLACE_EXISTING);
        check(java.util.Arrays.equals(Files.readAllBytes(annotationTarget),
                Files.readAllBytes(prepared)),
            "the prepared file is copied byte for byte");

        check(FastaIndexBuilder.buildIndex(genomeTarget.toFile()), "FASTA index built");
        check(Files.isRegularFile(Path.of(genomeTarget + ".fai")), "index file exists");

        File genomeFile = species.getGenomeFile();
        File annotationFile = species.getAnnotationFile();
        check(genomeFile != null && genomeFile.getName().equals(prefix + ".genome.fa"),
            "species resolves the imported genome");
        check(annotationFile != null && annotationFile.getName().equals(prefix + ".annotation.gff3"),
            "species resolves the imported annotation");
        check(species.hasGenomeFiles(), "species reports genome files");

        // --- 3. the six caches the import builds -------------------------------
        Path seq = species.getSequenceDir().toPath();
        File transcripts = seq.resolve(prefix + ".transcripts.fasta").toFile();
        File allTranscripts = seq.resolve(prefix + ".all_transcripts.fasta").toFile();
        File cds = seq.resolve(prefix + ".cds.fasta").toFile();
        File allCds = seq.resolve(prefix + ".all_cds.fasta").toFile();
        File proteins = seq.resolve(prefix + ".proteins.fasta").toFile();
        File allProteins = seq.resolve(prefix + ".all_proteins.fasta").toFile();

        check(TBtoolsSequenceExtractor.extractRepresentativeTranscripts(
            genomeFile, annotationFile, transcripts, "LONGEST_CDS").isSuccess(),
            "representative transcripts extracted");
        check(TBtoolsSequenceExtractor.extractAllTranscripts(
            genomeFile, annotationFile, allTranscripts).isSuccess(),
            "all transcripts extracted");
        check(TBtoolsSequenceExtractor.extractRepresentativeCDS(
            genomeFile, annotationFile, cds, "LONGEST_CDS").isSuccess(),
            "representative CDS extracted");
        check(TBtoolsSequenceExtractor.extractAllCDS(
            genomeFile, annotationFile, allCds).isSuccess(),
            "all CDS extracted");
        check(TBtoolsSequenceExtractor.extractRepresentativeProteins(
            genomeFile, annotationFile, proteins, "LONGEST_CDS").isSuccess(),
            "representative proteins extracted");
        check(TBtoolsSequenceExtractor.extractAllProteins(
            genomeFile, annotationFile, allProteins).isSuccess(),
            "all proteins extracted");

        List<File> caches = List.of(transcripts, allTranscripts, cds, allCds, proteins, allProteins);
        for (File cache : caches) {
            check(countRecords(cache) > 0, "cache has records: " + cache.getName()
                + " (" + countRecords(cache) + ")");
        }

        // --- 4. cleanup: staging and species removal leave nothing --------------
        Path speciesDir = species.getSpeciesDir().toPath();
        ValidationStaging.deleteQuietly(stagingDir.toFile());
        check(!Files.exists(stagingDir), "staging removed after the import");
        manager.discardSpecies("Sim", "1.0");
        check(!Files.exists(speciesDir), "species directory removed by the rollback helper");
        check(!Files.exists(annotationTarget), "imported annotation removed with the species");

        if (failures > 0) {
            throw new AssertionError(failures + " prepared-annotation import checks failed");
        }
        System.out.println("PASS prepared-annotation import: always fix, copy the fixed file, "
            + "index it and build all six caches (embedded ##FASTA covered)");
        System.exit(0);
    }

    private PreparedAnnotationImportRegression() {
    }
}