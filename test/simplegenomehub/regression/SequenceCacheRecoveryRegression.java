package simplegenomehub.regression;

import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.CachedSequenceLookup;
import simplegenomehub.util.fileio.GenomeFileExtensions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Regression for the import -> cache -> lookup chain behind "I cannot extract sequences".
 *
 * <p>Covers three separate defects: NCBI {@code .fna} genomes being imported and then
 * reported as missing genome files, derived caches being mistaken for the genome, and a
 * zero-byte cache from an earlier failed run being trusted forever.</p>
 */
public final class SequenceCacheRecoveryRegression {

    private static int failures;

    private static void check(boolean condition, String message) {
        System.out.println((condition ? "PASS " : "FAIL ") + message);
        if (!condition) {
            failures++;
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        Files.createDirectories(to.getParent());
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
    }

    public static void main(String[] args) throws Exception {
        Path work = Files.createTempDirectory("sgh-cache-recovery-");
        Path fixtures = Path.of(System.getProperty("legacy.fixtures", "test/fixtures/legacy-cds"))
            .toAbsolutePath();
        Path genomeFixture = fixtures.resolve("genome.fa");
        Path annotationFixture = fixtures.resolve("annotation.gff3");
        Path speciesRoot = work.resolve("Species");
        Files.createDirectories(speciesRoot);
        System.out.println("Cache recovery fixtures: " + fixtures);
        System.out.println("Cache recovery work dir: " + work);

        // --- extension rules ------------------------------------------------
        check(GenomeFileExtensions.isGenomeFasta("A.thaliana.1.0.genome.fna"), ".fna is a genome FASTA");
        check(GenomeFileExtensions.isGenomeFasta("x.genome.fasta.gz"), ".fasta.gz is a genome FASTA");
        check(GenomeFileExtensions.isGenomeFasta("x.genome.fsa"), ".fsa is a genome FASTA");
        check(GenomeFileExtensions.isDerivedSequenceFile("x.cds.fasta"), ".cds.fasta is derived");
        check(!GenomeFileExtensions.isDerivedSequenceFile("x.genome.fasta"), "genome is not derived");
        check(GenomeFileExtensions.isAnnotation("x.annotation.gff3"), ".gff3 is an annotation");
        check(!GenomeFileExtensions.isAnnotation("x.genome.fasta"), "FASTA is not an annotation");
        check("fna".equals(GenomeFileExtensions.extensionOf("x.genome.fna.gz")),
            "extensionOf removes the .gz suffix");

        // --- a species whose genome was imported as .fna --------------------
        SpeciesInfo species = new SpeciesInfo("Test", "1.0");
        species.initializeFileStructure(speciesRoot.toFile());
        String prefix = species.getSpeciesDirectoryName();
        copy(genomeFixture, species.getSequenceDir().toPath().resolve(prefix + ".genome.fna"));
        copy(annotationFixture, species.getAnnotationDir().toPath().resolve(prefix + ".annotation.gff3"));

        check(species.hasGenomeFiles(), ".fna genome counts as a genome file");
        check(species.getGenomeFile() != null && species.getGenomeFile().getName().endsWith(".fna"),
            "getGenomeFile returns the .fna genome");
        check(species.getAnnotationFile() != null
                && species.getAnnotationFile().getName().equals(prefix + ".annotation.gff3"),
            "getAnnotationFile returns the imported annotation");

        // A derived cache must never be mistaken for the genome.
        Files.write(species.getSequenceDir().toPath().resolve(prefix + ".cds.fasta"),
            ">fake\nATCG\n".getBytes(StandardCharsets.UTF_8));
        check(species.getGenomeFile().getName().endsWith(".genome.fna"),
            "a derived .cds.fasta is not picked as the genome");

        // --- a zero-byte cache left by an earlier failed run ----------------
        Path staleCds = species.getSequenceDir().toPath().resolve(prefix + ".cds.fasta");
        Files.write(staleCds, new byte[0]);
        CachedSequenceLookup lookup = new CachedSequenceLookup(species);
        check(!lookup.isCacheAvailable(), "empty caches are not reported as available");

        CachedSequenceLookup.LookupResult result = lookup.lookupSequencesEnhanced("pSingle");
        check(result.isSuccess(), "lookup regenerates the empty cache");
        check(result.getCdsSequence() != null && !result.getCdsSequence().isEmpty(),
            "regenerated cache yields a CDS for pSingle");
        check(Files.size(staleCds) > 0, "previously empty .cds.fasta now holds records");

        // --- a mismatching annotation is reported, never silently empty -----
        SpeciesInfo broken = new SpeciesInfo("Broken", "1.0");
        broken.initializeFileStructure(speciesRoot.toFile());
        String brokenPrefix = broken.getSpeciesDirectoryName();
        copy(genomeFixture, broken.getSequenceDir().toPath().resolve(brokenPrefix + ".genome.fasta"));
        String mismatch = new String(Files.readAllBytes(annotationFixture), StandardCharsets.UTF_8)
            .replace("pSingleChr", "chr1")
            .replace("mSingleChr", "chr2")
            .replace("pMultiChr", "chr3")
            .replace("mMultiChr", "chr4");
        Files.write(broken.getAnnotationDir().toPath().resolve(brokenPrefix + ".annotation.gff3"),
            mismatch.getBytes(StandardCharsets.UTF_8));

        CachedSequenceLookup.LookupResult brokenResult =
            new CachedSequenceLookup(broken).lookupSequencesEnhanced("pSingle");
        check(!brokenResult.isSuccess(), "mismatching annotation yields a failure, not an empty result");
        check(brokenResult.getErrorMessage() != null && !brokenResult.getErrorMessage().isEmpty(),
            "the failure explains why");
        System.out.println("  reason: " + brokenResult.getErrorMessage());

        if (failures > 0) {
            throw new AssertionError(failures + " cache recovery checks failed");
        }
        System.out.println("PASS cache recovery: .fna genomes, derived-file exclusion, empty-cache "
            + "regeneration and an explained failure for mismatching annotations");
    }

    private SequenceCacheRecoveryRegression() {
    }
}