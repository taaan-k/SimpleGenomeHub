/*
 * TBtools Sequence Extractor Wrapper
 * Integrates TBtools' mature GFF3/GTF processing capabilities
 */
package simplegenomehub.util.fileio;

import biocjava.bioIO.GFF.ExtractFeaturefromGFF3andGenome;
import biocjava.bioIO.GTF.ExtractFeaturefromGTFandGenome;
import biocjava.bioIO.GXF.GussorOfGtfAndGff;
import biocjava.bioDoer.GXFUtils.GXFToRepresentativeGXF;
import biocjava.bioDoer.GXFUtils.GXFfixer.GXFFix;
import simplegenomehub.i18n.I18n;

import java.io.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Wrapper class that integrates TBtools' proven sequence extraction logic
 * Supports both GFF3 and GTF formats with automatic format detection
 * Handles CDS phase, strand direction, and proper feature concatenation
 *
 * <p>TBtools reports its own progress but never fails loudly: a GFF whose
 * sequence IDs do not match the genome, an annotation that has no {@code exon}
 * rows, or a file that spells features in lower case all produce a valid but
 * empty FASTA. The hub used to pass that through as success, which is what users
 * saw as "extraction produces no sequences". Every public method here therefore
 * counts the records it actually wrote and turns an empty result into a failure
 * carrying a concrete reason.</p>
 *
 * @author SimpleGenomeHub
 */
public class TBtoolsSequenceExtractor {

    private static final Logger logger = Logger.getLogger(TBtoolsSequenceExtractor.class.getName());

    /** Upper bound for the diagnostic scans; only runs after an extraction failed. */
    private static final int MAX_DIAGNOSTIC_LINES = 200_000;

    private static final String FEATURE_EXON = "exon";
    private static final String FEATURE_CDS = "CDS";

    /**
     * Extraction result
     */
    public static class ExtractionResult {
        private boolean success;
        private String message;
        private int sequencesExtracted;
        private String outputFile;

        public ExtractionResult(boolean success, String message) {
            this.success = success;
            this.message = message;
            this.sequencesExtracted = 0;
        }

        // Getters and setters
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        public int getSequencesExtracted() { return sequencesExtracted; }
        public void setSequencesExtracted(int count) { this.sequencesExtracted = count; }
        public String getOutputFile() { return outputFile; }
        public void setOutputFile(String outputFile) { this.outputFile = outputFile; }
    }

    // ------------------------------------------------------------------
    // Public extraction API
    // ------------------------------------------------------------------

    /**
     * Extract ALL transcripts using TBtools logic (not just representative)
     */
    public static ExtractionResult extractAllTranscripts(
            File genomeFile, File annotationFile, File outputFile) {
        try {
            int count = writeFeatures(genomeFile, annotationFile, outputFile, FEATURE_EXON);
            boolean fromCds = false;
            if (count == 0) {
                // Plenty of annotations ship gene/mRNA/CDS only. Falling back to CDS keeps
                // the run useful instead of writing an empty file; the note says so.
                FeatureScan scan = scanAnnotation(annotationFile);
                if (!scan.has(FEATURE_EXON) && scan.has(FEATURE_CDS)) {
                    logger.info("Annotation has no exon rows; extracting transcripts from CDS records");
                    count = writeFeatures(genomeFile, annotationFile, outputFile, scan.spelling(FEATURE_CDS));
                    fromCds = count > 0;
                }
            }
            if (count == 0) {
                return emptyResult(outputFile, genomeFile, annotationFile,
                    I18n.t("extraction.task.transcripts"), FEATURE_EXON);
            }
            ExtractionResult result = succeed(outputFile, count);
            if (fromCds) {
                result.setMessage(I18n.t("extraction.note.transcriptsFromCds"));
            }
            logger.info("Extracted " + count + " transcripts (all)");
            return result;

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error extracting all transcripts", e);
            return new ExtractionResult(false, errorMessage(e));
        }
    }

    /**
     * Extract ALL CDS sequences using TBtools logic (not just representative)
     */
    public static ExtractionResult extractAllCDS(
            File genomeFile, File annotationFile, File outputFile) {
        try {
            int count = writeFeatures(genomeFile, annotationFile, outputFile, FEATURE_CDS);
            if (count == 0) {
                return emptyResult(outputFile, genomeFile, annotationFile,
                    I18n.t("extraction.task.cds"), FEATURE_CDS);
            }
            ExtractionResult result = succeed(outputFile, count);
            logger.info("Extracted " + count + " CDS sequences (all)");
            return result;

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error extracting all CDS", e);
            return new ExtractionResult(false, errorMessage(e));
        }
    }

    /**
     * Extract ALL protein sequences using TBtools logic with translation (not just representative)
     */
    public static ExtractionResult extractAllProteins(
            File genomeFile, File annotationFile, File outputFile) {
        File tempCdsFile = null;
        try {
            tempCdsFile = File.createTempFile("simplegenomehub_all_cds_", ".fasta");
            ExtractionResult cdsResult = extractAllCDS(genomeFile, annotationFile, tempCdsFile);
            if (!cdsResult.isSuccess()) {
                // Leave no zero-byte file behind: a later "file exists" check would treat
                // it as a finished cache and never try again.
                discard(outputFile);
                return new ExtractionResult(false,
                    I18n.t("extraction.error.proteinNeedsCds", "error", cdsResult.getMessage()));
            }
            int proteinCount = translateCDSToProteins(tempCdsFile, outputFile);
            if (proteinCount == 0) {
                return emptyResult(outputFile, genomeFile, annotationFile,
                    I18n.t("extraction.task.proteins"), FEATURE_CDS);
            }
            ExtractionResult result = succeed(outputFile, proteinCount);
            logger.info("Translated " + proteinCount + " proteins (all)");
            return result;

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error extracting all proteins", e);
            return new ExtractionResult(false, errorMessage(e));
        } finally {
            discard(tempCdsFile);
        }
    }

    /**
     * Extract representative transcripts using TBtools logic
     */
    public static ExtractionResult extractRepresentativeTranscripts(
            File genomeFile, File annotationFile, File outputFile, String criteria) {
        File tempRepGff = null;
        try {
            GussorOfGtfAndGff.FileType fileType = GussorOfGtfAndGff.predictFileType(annotationFile);
            logger.info("Detected annotation format: " + fileType);

            tempRepGff = File.createTempFile("simplegenomehub_representative_transcripts_", ".gff3");
            GXFToRepresentativeGXF.filter(annotationFile, tempRepGff, FEATURE_CDS, "(.*exon.*)|(.*UTR.*)");

            int count = writeFeatures(genomeFile, tempRepGff, outputFile, FEATURE_EXON);
            boolean fellBack = false;
            if (count == 0) {
                // The representative filter can keep no exon row (annotations without
                // isoforms, or gene/CDS-only files). Retry against the full annotation so
                // the user still receives sequences; the note records what happened.
                count = writeFeatures(genomeFile, annotationFile, outputFile, FEATURE_EXON);
                fellBack = count > 0;
                if (count == 0) {
                    FeatureScan scan = scanAnnotation(annotationFile);
                    if (!scan.has(FEATURE_EXON) && scan.has(FEATURE_CDS)) {
                        count = writeFeatures(genomeFile, annotationFile, outputFile, scan.spelling(FEATURE_CDS));
                        fellBack = count > 0;
                    }
                }
            }
            if (count == 0) {
                return emptyResult(outputFile, genomeFile, annotationFile,
                    I18n.t("extraction.task.transcripts"), FEATURE_EXON);
            }

            ExtractionResult result = succeed(outputFile, count);
            if (fellBack) {
                result.setMessage(I18n.t("extraction.note.representativeFallbackTranscripts"));
            }
            logger.info("Extracted " + count + " representative transcripts");
            return result;

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error extracting representative transcripts", e);
            return new ExtractionResult(false, errorMessage(e));
        } finally {
            discard(tempRepGff);
        }
    }

    /**
     * Extract representative CDS sequences using TBtools logic
     */
    public static ExtractionResult extractRepresentativeCDS(
            File genomeFile, File annotationFile, File outputFile, String criteria) {
        File tempRepGff = null;
        try {
            GussorOfGtfAndGff.FileType fileType = GussorOfGtfAndGff.predictFileType(annotationFile);
            logger.info("Detected annotation format: " + fileType);

            tempRepGff = File.createTempFile("simplegenomehub_representative_cds_", ".gff3");
            GXFToRepresentativeGXF.filter(annotationFile, tempRepGff, FEATURE_CDS);

            int count = writeFeatures(genomeFile, tempRepGff, outputFile, FEATURE_CDS);
            boolean fellBack = false;
            if (count == 0) {
                count = writeFeatures(genomeFile, annotationFile, outputFile, FEATURE_CDS);
                fellBack = count > 0;
            }
            if (count == 0) {
                return emptyResult(outputFile, genomeFile, annotationFile,
                    I18n.t("extraction.task.cds"), FEATURE_CDS);
            }

            ExtractionResult result = succeed(outputFile, count);
            if (fellBack) {
                result.setMessage(I18n.t("extraction.note.representativeFallbackCds"));
            }
            logger.info("Extracted " + count + " representative CDS sequences");
            return result;

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error extracting representative CDS", e);
            return new ExtractionResult(false, errorMessage(e));
        } finally {
            discard(tempRepGff);
        }
    }

    /**
     * Extract representative protein sequences using TBtools logic with translation
     */
    public static ExtractionResult extractRepresentativeProteins(
            File genomeFile, File annotationFile, File outputFile, String criteria) {
        File tempCdsFile = null;
        try {
            tempCdsFile = File.createTempFile("simplegenomehub_representative_cds_seq_", ".fasta");

            ExtractionResult cdsResult = extractRepresentativeCDS(genomeFile, annotationFile, tempCdsFile, criteria);
            if (!cdsResult.isSuccess()) {
                // Same as extractAllProteins: never leave an empty protein file behind.
                discard(outputFile);
                return new ExtractionResult(false,
                    I18n.t("extraction.error.proteinNeedsCds", "error", cdsResult.getMessage()));
            }

            int proteinCount = translateCDSToProteins(tempCdsFile, outputFile);
            if (proteinCount == 0) {
                return emptyResult(outputFile, genomeFile, annotationFile,
                    I18n.t("extraction.task.proteins"), FEATURE_CDS);
            }

            ExtractionResult result = succeed(outputFile, proteinCount);
            logger.info("Translated " + proteinCount + " representative proteins");
            return result;

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error extracting representative proteins", e);
            return new ExtractionResult(false, errorMessage(e));
        } finally {
            discard(tempCdsFile);
        }
    }

    /**
     * Extract promoter sequences (upstream regions of CDS) using TBtools
     *
     * @param genomeFile Genome FASTA file
     * @param annotationFile GFF3/GTF annotation file
     * @param outputFile Output FASTA file for promoters
     * @param upstreamLength Length of upstream region to extract (in bp)
     * @return Extraction result with statistics
     */
    public static ExtractionResult extractPromoters(File genomeFile, File annotationFile,
                                                   File outputFile, int upstreamLength) {
        try {
            logger.info("Extracting promoter sequences (upstream of CDS: " + upstreamLength + " bp)...");

            int count = writeFeatures(genomeFile, annotationFile, outputFile, FEATURE_CDS, upstreamLength);
            if (count == 0) {
                return emptyResult(outputFile, genomeFile, annotationFile,
                    I18n.t("extraction.task.promoters"), FEATURE_CDS);
            }

            ExtractionResult result = succeed(outputFile, count);
            logger.info("Extracted " + count + " promoter sequences");
            return result;

        } catch (Exception e) {
            String errorMsg = I18n.t("extraction.error.failed", "error", errorMessage(e));
            logger.log(Level.SEVERE, "Failed to extract promoters", e);
            return new ExtractionResult(false, errorMsg);
        }
    }

    // ------------------------------------------------------------------
    // Extraction plumbing
    // ------------------------------------------------------------------

    /** Extracts the requested feature type and returns the number of records written. */
    private static int writeFeatures(File genomeFile, File annotationFile, File outputFile,
                                     String requestedFeature) throws Exception {
        return writeFeatures(genomeFile, annotationFile, outputFile, requestedFeature, 0);
    }

    /**
     * Extracts {@code requestedFeature} into {@code outputFile} and returns the record count.
     * A non-positive {@code upstreamBases} means "whole feature"; a positive value extracts
     * only the upstream region (promoter mode).
     */
    private static int writeFeatures(File genomeFile, File annotationFile, File outputFile,
                                     String requestedFeature, int upstreamBases) throws Exception {
        boolean promoterMode = upstreamBases > 0;
        int count = runFeatureExtraction(genomeFile, annotationFile, outputFile,
            requestedFeature, promoterMode, upstreamBases);
        if (count > 0) {
            return count;
        }

        // TBtools compares feature names case-sensitively while GFF3/GTF do not:
        // a file that writes "cds" matched nothing. Retry with the file's own spelling.
        String actualSpelling = findFeatureSpelling(annotationFile, requestedFeature);
        if (actualSpelling != null && !actualSpelling.equals(requestedFeature)) {
            logger.info("Feature '" + requestedFeature + "' matched nothing; retrying with '"
                + actualSpelling + "' from the annotation");
            int retried = runFeatureExtraction(genomeFile, annotationFile, outputFile,
                actualSpelling, promoterMode, upstreamBases);
            if (retried > 0) {
                return retried;
            }
        }
        return count;
    }

    /** One format-aware TBtools call; returns the number of records it wrote. */
    private static int runFeatureExtraction(File genomeFile, File annotationFile, File outputFile,
                                            String featureType, boolean promoterMode,
                                            int upstreamBases) throws Exception {
        GussorOfGtfAndGff.FileType fileType = GussorOfGtfAndGff.predictFileType(annotationFile);
        if (fileType == GussorOfGtfAndGff.FileType.GFF3) {
            ExtractFeaturefromGFF3andGenome extractor = new ExtractFeaturefromGFF3andGenome();
            try {
                extractor.setGff3File(annotationFile.getAbsolutePath());
                extractor.setInGenome(genomeFile.getAbsolutePath());
                extractor.setOutFeatureFile(outputFile.getAbsolutePath());
                if (promoterMode) {
                    extractor.setUpStreamBases(upstreamBases);
                    extractor.setDownStreamBases(0);
                    extractor.setOnlyUpOrDownStreamBases(true);
                    extractor.setAddUpDownN(true);
                }
                extractor.process(featureType, "Parent", true);
            } finally {
                closeQuietly(extractor);
            }
        } else if (fileType == GussorOfGtfAndGff.FileType.GTF) {
            ExtractFeaturefromGTFandGenome extractor = new ExtractFeaturefromGTFandGenome();
            // The GTF extractor has no close() method of its own.
            extractor.setGtfFile(annotationFile.getAbsolutePath());
            extractor.setInGenome(genomeFile.getAbsolutePath());
            extractor.setOutFeatureFile(outputFile.getAbsolutePath());
            if (promoterMode) {
                extractor.setUpStreamBases(upstreamBases);
                extractor.setDownStreamBases(0);
                extractor.setOnlyUpOrDownStreamBases(true);
                extractor.setAddUpDownN(true);
            }
            extractor.process(featureType, "transcript_id", true);
        } else {
            throw new IllegalArgumentException("Unsupported annotation format: " + fileType);
        }
        return countSequencesInFile(outputFile);
    }

    private static ExtractionResult succeed(File outputFile, int count) {
        ExtractionResult result = new ExtractionResult(true, "");
        result.setSequencesExtracted(count);
        result.setOutputFile(outputFile.getAbsolutePath());
        return result;
    }

    /**
     * Builds the failure for a run that wrote nothing, and removes the empty file so
     * downstream "file exists" checks do not mistake it for a finished cache.
     */
    private static ExtractionResult emptyResult(File outputFile, File genomeFile,
                                                File annotationFile, String task,
                                                String requestedFeature) {
        discard(outputFile);
        String reason = describeEmptyExtraction(genomeFile, annotationFile, requestedFeature);
        return new ExtractionResult(false,
            I18n.t("extraction.error.empty", "task", task, "reason", reason));
    }

    /** Explains why nothing was extracted; never throws. */
    private static String describeEmptyExtraction(File genomeFile, File annotationFile,
                                                  String requestedFeature) {
        try {
            FeatureScan scan = scanAnnotation(annotationFile);
            if (!scan.has(requestedFeature)) {
                return I18n.t("extraction.reason.noFeature",
                    "feature", requestedFeature,
                    "features", scan.describe());
            }

            ChromosomeIdChecker.ConsistencyResult ids =
                ChromosomeIdChecker.checkConsistency(genomeFile, annotationFile);
            if (ids != null && ids.getCommonIds().isEmpty()) {
                return I18n.t("extraction.reason.idMismatch",
                    "annotationIds", sample(ids.getAnnotationIds()),
                    "genomeIds", sample(ids.getGenomeIds()));
            }
            if (ids != null && ids.getOverlapPercentage() < 90.0) {
                return I18n.t("extraction.reason.partialIdMismatch",
                    "percent", String.format(Locale.ROOT, "%.0f", ids.getOverlapPercentage()),
                    "annotationIds", sample(ids.getAnnotationIds()),
                    "genomeIds", sample(ids.getGenomeIds()));
            }
            return I18n.t("extraction.reason.noRecords",
                "feature", scan.spelling(requestedFeature),
                "features", scan.describe());
        } catch (Throwable diagnosticFailure) {
            logger.log(Level.FINE, "Could not diagnose the empty extraction", diagnosticFailure);
            return I18n.t("extraction.reason.unknown",
                "error", String.valueOf(diagnosticFailure.getMessage()));
        }
    }

    /** "chr1, chr2, chr3 (+12 more)" — enough for the user to spot the pattern. */
    private static String sample(Set<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return "-";
        }
        List<String> sorted = new ArrayList<>(ids);
        java.util.Collections.sort(sorted);
        int shown = Math.min(3, sorted.size());
        StringBuilder text = new StringBuilder(String.join(", ", sorted.subList(0, shown)));
        if (sorted.size() > shown) {
            text.append(I18n.t("extraction.reason.moreIds", "count", sorted.size() - shown));
        }
        return text.toString();
    }

    private static String errorMessage(Exception e) {
        return I18n.t("extraction.error.failed", "error",
            e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }

    /**
     * Feature spellings found in an annotation file, keyed by lower-case name.
     * GFF3/GTF feature names are case-insensitive, TBtools is not.
     */
    private static final class FeatureScan {
        private final Map<String, String> spellings = new LinkedHashMap<>();
        private final Set<String> allTypes = new LinkedHashSet<>();

        boolean has(String feature) {
            return feature != null && spellings.containsKey(feature.toLowerCase(Locale.ROOT));
        }

        String spelling(String feature) {
            return feature == null ? null : spellings.get(feature.toLowerCase(Locale.ROOT));
        }

        String describe() {
            if (allTypes.isEmpty()) {
                return "-";
            }
            List<String> sorted = new ArrayList<>(allTypes);
            java.util.Collections.sort(sorted, String.CASE_INSENSITIVE_ORDER);
            int shown = Math.min(6, sorted.size());
            StringBuilder text = new StringBuilder(String.join(", ", sorted.subList(0, shown)));
            if (sorted.size() > shown) {
                text.append(I18n.t("extraction.reason.moreTypes", "count", sorted.size() - shown));
            }
            return text.toString();
        }
    }

    /** Scans the third column of the annotation to learn which feature types exist. */
    private static FeatureScan scanAnnotation(File annotationFile) {
        FeatureScan scan = new FeatureScan();
        if (annotationFile == null || !annotationFile.isFile()) {
            return scan;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(annotationFile), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            int linesRead = 0;
            while ((line = reader.readLine()) != null && linesRead < MAX_DIAGNOSTIC_LINES) {
                linesRead++;
                if (line.startsWith("##FASTA")) {
                    break;
                }
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] fields = line.split("\t", -1);
                if (fields.length < 3 || fields[2].isEmpty()) {
                    continue;
                }
                String feature = fields[2].trim();
                scan.allTypes.add(feature);
                scan.spellings.putIfAbsent(feature.toLowerCase(Locale.ROOT), feature);
            }
        } catch (IOException e) {
            logger.log(Level.FINE, "Could not scan annotation feature types", e);
        }
        return scan;
    }

    /** Returns the literal spelling of {@code feature} used by the annotation, or null. */
    private static String findFeatureSpelling(File annotationFile, String feature) {
        return scanAnnotation(annotationFile).spelling(feature);
    }

    private static void closeQuietly(ExtractFeaturefromGFF3andGenome extractor) {
        try {
            extractor.close();
        } catch (Exception e) {
            logger.log(Level.FINE, "Failed to close the GFF3 extractor", e);
        }
    }

    private static void discard(File file) {
        if (file != null && file.isFile() && !file.delete()) {
            file.deleteOnExit();
        }
    }

    // ------------------------------------------------------------------
    // Translation
    // ------------------------------------------------------------------

    /**
     * Translate CDS sequences to protein sequences
     */
    private static int translateCDSToProteins(File cdsFile, File proteinFile) throws IOException {
        // Standard genetic code table
        java.util.Map<String, String> geneticCode = createGeneticCodeTable();

        int proteinCount = 0;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                 new FileInputStream(cdsFile), java.nio.charset.StandardCharsets.UTF_8));
             PrintWriter writer = new PrintWriter(new OutputStreamWriter(
                 new FileOutputStream(proteinFile), java.nio.charset.StandardCharsets.UTF_8))) {

            String line;
            StringBuilder currentSeq = new StringBuilder();
            String currentHeader = null;

            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if (line.startsWith(">")) {
                    // Process previous sequence
                    if (currentHeader != null && currentSeq.length() > 0) {
                        String protein = translateSequence(currentSeq.toString(), geneticCode);
                        if (!protein.isEmpty()) {
                            // Convert CDS header to protein header
                            String proteinHeader = currentHeader.replace("[CDS", "[protein").replace("_cds", "_protein");
                            writer.println(proteinHeader);

                            // Write protein sequence in lines of 80 characters
                            for (int i = 0; i < protein.length(); i += 80) {
                                writer.println(protein.substring(i, Math.min(i + 80, protein.length())));
                            }
                            proteinCount++;
                        }
                    }

                    // Start new sequence
                    currentHeader = line;
                    currentSeq = new StringBuilder();
                } else {
                    currentSeq.append(line.toUpperCase(Locale.ROOT));
                }
            }

            // Process last sequence
            if (currentHeader != null && currentSeq.length() > 0) {
                String protein = translateSequence(currentSeq.toString(), geneticCode);
                if (!protein.isEmpty()) {
                    String proteinHeader = currentHeader.replace("[CDS", "[protein").replace("_cds", "_protein");
                    writer.println(proteinHeader);

                    for (int i = 0; i < protein.length(); i += 80) {
                        writer.println(protein.substring(i, Math.min(i + 80, protein.length())));
                    }
                    proteinCount++;
                }
            }
        }

        return proteinCount;
    }

    /**
     * Translate DNA sequence to protein
     */
    private static String translateSequence(String dnaSequence, java.util.Map<String, String> geneticCode) {
        StringBuilder protein = new StringBuilder();

        for (int i = 0; i < dnaSequence.length() - 2; i += 3) {
            String codon = dnaSequence.substring(i, i + 3).toUpperCase(Locale.ROOT);
            String aminoAcid = geneticCode.getOrDefault(codon, "X");
            protein.append(aminoAcid);

            // Stop at stop codon
            if ("*".equals(aminoAcid)) {
                break;
            }
        }

        return protein.toString();
    }

    /**
     * Create standard genetic code table
     */
    private static java.util.Map<String, String> createGeneticCodeTable() {
        java.util.Map<String, String> code = new java.util.HashMap<>();

        // Standard genetic code
        code.put("TTT", "F"); code.put("TTC", "F"); code.put("TTA", "L"); code.put("TTG", "L");
        code.put("TCT", "S"); code.put("TCC", "S"); code.put("TCA", "S"); code.put("TCG", "S");
        code.put("TAT", "Y"); code.put("TAC", "Y"); code.put("TAA", "*"); code.put("TAG", "*");
        code.put("TGT", "C"); code.put("TGC", "C"); code.put("TGA", "*"); code.put("TGG", "W");

        code.put("CTT", "L"); code.put("CTC", "L"); code.put("CTA", "L"); code.put("CTG", "L");
        code.put("CCT", "P"); code.put("CCC", "P"); code.put("CCA", "P"); code.put("CCG", "P");
        code.put("CAT", "H"); code.put("CAC", "H"); code.put("CAA", "Q"); code.put("CAG", "Q");
        code.put("CGT", "R"); code.put("CGC", "R"); code.put("CGA", "R"); code.put("CGG", "R");

        code.put("ATT", "I"); code.put("ATC", "I"); code.put("ATA", "I"); code.put("ATG", "M");
        code.put("ACT", "T"); code.put("ACC", "T"); code.put("ACA", "T"); code.put("ACG", "T");
        code.put("AAT", "N"); code.put("AAC", "N"); code.put("AAA", "K"); code.put("AAG", "K");
        code.put("AGT", "S"); code.put("AGC", "S"); code.put("AGA", "R"); code.put("AGG", "R");

        code.put("GTT", "V"); code.put("GTC", "V"); code.put("GTA", "V"); code.put("GTG", "V");
        code.put("GCT", "A"); code.put("GCC", "A"); code.put("GCA", "A"); code.put("GCG", "A");
        code.put("GAT", "D"); code.put("GAC", "D"); code.put("GAA", "E"); code.put("GAG", "E");
        code.put("GGT", "G"); code.put("GGC", "G"); code.put("GGA", "G"); code.put("GGG", "G");

        return code;
    }

    /**
     * Count sequences in a FASTA file
     */
    private static int countSequencesInFile(File fastaFile) {
        int count = 0;
        if (fastaFile == null || !fastaFile.isFile()) {
            return 0;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(fastaFile), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(">")) {
                    count++;
                }
            }
        } catch (IOException e) {
            logger.warning("Failed to count sequences in file: " + e.getMessage());
        }
        return count;
    }

    // ------------------------------------------------------------------
    // Format helpers and annotation repair
    // ------------------------------------------------------------------

    /**
     * Check if file format is supported
     */
    public static boolean isSupportedFormat(File annotationFile) {
        try {
            GussorOfGtfAndGff.FileType fileType = GussorOfGtfAndGff.predictFileType(annotationFile);
            return fileType == GussorOfGtfAndGff.FileType.GFF3 || fileType == GussorOfGtfAndGff.FileType.GTF;
        } catch (Exception e) {
            logger.warning("Could not determine file format: " + e.getMessage());
            return false;
        }
    }

    /**
     * Get file format string for display
     */
    public static String getFileFormatString(File annotationFile) {
        try {
            GussorOfGtfAndGff.FileType fileType = GussorOfGtfAndGff.predictFileType(annotationFile);
            return fileType.toString();
        } catch (Exception e) {
            return "Unknown";
        }
    }

    /**
     * Run TBtools GXF Fix on a copied annotation file and replace it in place.
     * Only applies to GFF3 annotations; other supported formats are left unchanged.
     */
    public static ExtractionResult fixAnnotationFileInPlace(File annotationFile) {
        File tempOutput = null;

        try {
            if (annotationFile == null || !annotationFile.isFile() || !annotationFile.canRead()) {
                return new ExtractionResult(false, "Annotation file is missing or unreadable");
            }

            GussorOfGtfAndGff.FileType fileType = GussorOfGtfAndGff.predictFileType(annotationFile);
            if (fileType != GussorOfGtfAndGff.FileType.GFF3) {
                ExtractionResult skipped = new ExtractionResult(true,
                    "Skipped GXF Fix for non-GFF3 annotation: " + fileType);
                skipped.setOutputFile(annotationFile.getAbsolutePath());
                return skipped;
            }

            File parentDir = annotationFile.getParentFile();
            String fileName = annotationFile.getName();
            String suffix = fileName.toLowerCase(Locale.ROOT).endsWith(".gff3") ? ".gff3" : ".gff";
            tempOutput = File.createTempFile("tbtools_gxffix_", suffix, parentDir);

            GXFFix fixer = new GXFFix();
            fixer.setInGXF(annotationFile);
            fixer.setOutGXF(tempOutput);
            fixer.process();

            if (!tempOutput.exists() || tempOutput.length() == 0L) {
                return new ExtractionResult(false, "TBtools GXF Fix produced an empty output file");
            }

            java.nio.file.Files.move(
                tempOutput.toPath(),
                annotationFile.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            );

            ExtractionResult result = new ExtractionResult(true, "TBtools GXF Fix completed");
            result.setOutputFile(annotationFile.getAbsolutePath());
            return result;

        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error running TBtools GXF Fix", e);
            return new ExtractionResult(false, "Error: " + e.getMessage());
        } finally {
            if (tempOutput != null && tempOutput.exists()) {
                tempOutput.delete();
            }
        }
    }
}