package simplegenomehub.regression;

import simplegenomehub.util.fileio.TBtoolsSequenceExtractor;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Regression for the "extraction produces no sequences" complaints.
 *
 * <p>Each case reproduces a real annotation/genome combination that used to end as a
 * zero-byte FASTA reported as success. The contract enforced here is: either the file
 * holds records and {@link TBtoolsSequenceExtractor.ExtractionResult#getSequencesExtracted()}
 * reports the real count, or the call fails with a reason and leaves no file behind.</p>
 *
 * <p>Runs without any GUI or user configuration; all inputs and outputs live in a
 * temporary directory so the checkout stays clean.</p>
 */
public final class ExtractionContractRegression {

    private static int failures;
    private static File genome;

    private static void check(boolean condition, String message) {
        System.out.println((condition ? "PASS " : "FAIL ") + message);
        if (!condition) {
            failures++;
        }
    }

    private static int countFasta(File file) {
        if (file == null || !file.exists()) {
            return -1;
        }
        int count = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(">")) {
                    count++;
                }
            }
        } catch (IOException e) {
            return -2;
        }
        return count;
    }

    private static File write(Path directory, String name, String content) throws IOException {
        Path path = directory.resolve(name);
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
        return path.toFile();
    }

    private static void assertSuccess(String label, TBtoolsSequenceExtractor.ExtractionResult result,
                                      File file, int expected) {
        check(result.isSuccess(), label + ": success flag");
        check(result.getSequencesExtracted() == expected,
            label + ": reported count=" + result.getSequencesExtracted() + " expected=" + expected);
        check(countFasta(file) == expected,
            label + ": file records=" + countFasta(file) + " expected=" + expected);
    }

    private static void assertFailure(String label, TBtoolsSequenceExtractor.ExtractionResult result,
                                      File file) {
        check(!result.isSuccess(), label + ": failure reported");
        check(result.getMessage() != null && !result.getMessage().trim().isEmpty(),
            label + ": failure carries a reason");
        check(!file.exists(), label + ": no empty output file left behind");
    }

    public static void main(String[] args) throws Exception {
        Path work = Files.createTempDirectory("sgh-extraction-contract-");
        Path fixtures = Path.of(System.getProperty("legacy.fixtures", "test/fixtures/legacy-cds"))
            .toAbsolutePath();
        // TBtools writes a *.TBtools.fa cache next to the genome, so never use the fixture itself.
        Path genomeCopy = work.resolve("genome.fa");
        Files.copy(fixtures.resolve("genome.fa"), genomeCopy, StandardCopyOption.REPLACE_EXISTING);
        genome = genomeCopy.toFile();
        System.out.println("Extraction contract fixtures: " + fixtures);
        System.out.println("Extraction contract work dir: " + work);

        String good = "##gff-version 3\n"
            + "pSingleChr\tf\tgene\t7\t24\t.\t+\t.\tID=g1\n"
            + "pSingleChr\tf\tmRNA\t7\t24\t.\t+\t.\tID=t1;Parent=g1\n"
            + "pSingleChr\tf\texon\t7\t24\t.\t+\t.\tID=e1;Parent=t1\n"
            + "pSingleChr\tf\tCDS\t7\t24\t.\t+\t0\tID=c1;Parent=t1\n";
        File goodGff = write(work, "good.gff3", good);

        // 1) Baseline.
        File transcripts = work.resolve("good_transcripts.fa").toFile();
        File cds = work.resolve("good_cds.fa").toFile();
        File proteins = work.resolve("good_proteins.fa").toFile();
        assertSuccess("baseline transcripts",
            TBtoolsSequenceExtractor.extractAllTranscripts(genome, goodGff, transcripts), transcripts, 1);
        assertSuccess("baseline cds",
            TBtoolsSequenceExtractor.extractAllCDS(genome, goodGff, cds), cds, 1);
        assertSuccess("baseline proteins",
            TBtoolsSequenceExtractor.extractAllProteins(genome, goodGff, proteins), proteins, 1);

        // 2) Sequence IDs that do not match the genome: the classic empty-file complaint.
        File mismatchGff = write(work, "mismatch.gff3", good.replace("pSingleChr", "chr1"));
        File mismatchCds = work.resolve("mismatch_cds.fa").toFile();
        TBtoolsSequenceExtractor.ExtractionResult mismatchResult =
            TBtoolsSequenceExtractor.extractAllCDS(genome, mismatchGff, mismatchCds);
        assertFailure("id-mismatch cds", mismatchResult, mismatchCds);
        assertFailure("id-mismatch transcripts",
            TBtoolsSequenceExtractor.extractAllTranscripts(genome, mismatchGff,
                work.resolve("mismatch_transcripts.fa").toFile()),
            work.resolve("mismatch_transcripts.fa").toFile());
        assertFailure("id-mismatch proteins",
            TBtoolsSequenceExtractor.extractAllProteins(genome, mismatchGff,
                work.resolve("mismatch_proteins.fa").toFile()),
            work.resolve("mismatch_proteins.fa").toFile());
        assertFailure("id-mismatch representative cds",
            TBtoolsSequenceExtractor.extractRepresentativeCDS(genome, mismatchGff,
                work.resolve("mismatch_rep_cds.fa").toFile(), "LONGEST_CDS"),
            work.resolve("mismatch_rep_cds.fa").toFile());
        assertFailure("id-mismatch promoters",
            TBtoolsSequenceExtractor.extractPromoters(genome, mismatchGff,
                work.resolve("mismatch_promoters.fa").toFile(), 100),
            work.resolve("mismatch_promoters.fa").toFile());

        // 3) No exon rows: transcripts fall back to CDS instead of writing nothing.
        File noExonGff = write(work, "no-exon.gff3", "##gff-version 3\n"
            + "pSingleChr\tf\tgene\t7\t24\t.\t+\t.\tID=g1\n"
            + "pSingleChr\tf\tmRNA\t7\t24\t.\t+\t.\tID=t1;Parent=g1\n"
            + "pSingleChr\tf\tCDS\t7\t24\t.\t+\t0\tID=c1;Parent=t1\n");
        File noExonOut = work.resolve("no-exon_transcripts.fa").toFile();
        TBtoolsSequenceExtractor.ExtractionResult noExonResult =
            TBtoolsSequenceExtractor.extractAllTranscripts(genome, noExonGff, noExonOut);
        assertSuccess("no-exon transcripts (CDS fallback)", noExonResult, noExonOut, 1);
        check(noExonResult.getMessage() != null && !noExonResult.getMessage().isEmpty(),
            "no-exon transcripts: fallback is explained in the result message");

        // 4) No CDS rows: CDS extraction fails with a reason, transcripts still work.
        File noCdsGff = write(work, "no-cds.gff3", "##gff-version 3\n"
            + "pSingleChr\tf\tgene\t7\t24\t.\t+\t.\tID=g1\n"
            + "pSingleChr\tf\tmRNA\t7\t24\t.\t+\t.\tID=t1;Parent=g1\n"
            + "pSingleChr\tf\texon\t7\t24\t.\t+\t.\tID=e1;Parent=t1\n");
        File noCdsOut = work.resolve("no-cds_cds.fa").toFile();
        assertFailure("no-cds extraction",
            TBtoolsSequenceExtractor.extractAllCDS(genome, noCdsGff, noCdsOut), noCdsOut);
        File noCdsTranscripts = work.resolve("no-cds_transcripts.fa").toFile();
        assertSuccess("no-cds transcripts",
            TBtoolsSequenceExtractor.extractAllTranscripts(genome, noCdsGff, noCdsTranscripts),
            noCdsTranscripts, 1);

        // 5) Lower-case feature names: TBtools is case sensitive, GFF3 is not.
        File lowerGff = write(work, "lowercase.gff3", good.replace("\tCDS\t", "\tcds\t"));
        File lowerOut = work.resolve("lowercase_cds.fa").toFile();
        assertSuccess("lowercase cds",
            TBtoolsSequenceExtractor.extractAllCDS(genome, lowerGff, lowerOut), lowerOut, 1);

        // 6) GTF: the reported count used to be 0 even for a complete extraction.
        File gtf = write(work, "simple.gtf",
            "pSingleChr\tf\tgene\t7\t24\t.\t+\t.\tgene_id \"g1\";\n"
                + "pSingleChr\tf\ttranscript\t7\t24\t.\t+\t.\tgene_id \"g1\"; transcript_id \"t1\";\n"
                + "pSingleChr\tf\texon\t7\t24\t.\t+\t.\tgene_id \"g1\"; transcript_id \"t1\";\n"
                + "pSingleChr\tf\tCDS\t7\t24\t.\t+\t0\tgene_id \"g1\"; transcript_id \"t1\";\n");
        File gtfTranscripts = work.resolve("gtf_transcripts.fa").toFile();
        File gtfCds = work.resolve("gtf_cds.fa").toFile();
        assertSuccess("gtf transcripts",
            TBtoolsSequenceExtractor.extractAllTranscripts(genome, gtf, gtfTranscripts), gtfTranscripts, 1);
        assertSuccess("gtf cds",
            TBtoolsSequenceExtractor.extractAllCDS(genome, gtf, gtfCds), gtfCds, 1);

        // 7) A stale zero-byte cache from an older run is replaced, not trusted.
        File stale = work.resolve("stale_cds.fa").toFile();
        Files.write(stale.toPath(), new byte[0]);
        assertSuccess("stale empty file regenerated",
            TBtoolsSequenceExtractor.extractAllCDS(genome, goodGff, stale), stale, 1);

        List<String> reasons = new ArrayList<>();
        reasons.add(mismatchResult.getMessage());
        System.out.println("Sample failure reasons:");
        for (String reason : reasons) {
            System.out.println("  - " + reason);
        }

        if (failures > 0) {
            throw new AssertionError(failures + " extraction contract checks failed");
        }
        System.out.println("PASS extraction contract: counts are real, empty results fail with a reason, "
            + "no zero-byte outputs, CDS fallback, case-insensitive features, GTF counts");
    }

    private ExtractionContractRegression() {
    }
}