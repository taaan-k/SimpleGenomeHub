package simplegenomehub.genefamily.identify;

import simplegenomehub.blast.BlastConfig;
import simplegenomehub.blast.BlastDatabaseManager;
import simplegenomehub.blast.model.BlastDatabase;
import simplegenomehub.genefamily.FamilyAnnotationIndex;
import simplegenomehub.genefamily.FamilyRunMetadata;
import simplegenomehub.genefamily.GeneFamilyStorage;
import simplegenomehub.genefamily.model.BlastpHit;
import simplegenomehub.genefamily.model.FamilyCandidate;
import simplegenomehub.genefamily.model.FamilySeed;
import simplegenomehub.genefamily.model.HmmDomainHit;
import simplegenomehub.genefamily.model.IdentificationRequest;
import simplegenomehub.genefamily.model.IdentificationResult;
import simplegenomehub.model.SpeciesInfo;
import simplegenomehub.util.fileio.BundledToolLocator;
import simplegenomehub.util.fileio.BundledToolRunner;
import simplegenomehub.util.fileio.GeneSetSupport;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Runs the identification step: the profile search, the similarity search, and the merge.
 *
 * <p>Both channels run whenever they physically can. The profile search needs an HMM; the
 * similarity search needs seed proteins. A seed that only carries one of the two is reported
 * rather than silently short-changing the result.</p>
 *
 * <p>Every artefact is written under {@code s01_identify/<runId>/} and described by
 * {@code run-metadata.txt}, so two runs can always be compared afterwards.</p>
 */
public final class FamilyIdentificationService {

    private static final Logger logger =
        Logger.getLogger(FamilyIdentificationService.class.getName());

    /** Records which protein set the shared BLAST database was built from. */
    private static final String DATABASE_STAMP_NAME = "protein.stamp";

    /** Progress messages; called from the worker thread. */
    public interface Progress {
        void message(String text);
    }

    /** Cancellation token that also terminates the tool currently running. */
    public static final class Control {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private volatile BundledToolRunner.Handle currentTool;

        public boolean isCancelled() {
            return cancelled.get();
        }

        /** Flags the run as cancelled and kills the tool that is running right now. */
        public void cancel() {
            cancelled.set(true);
            BundledToolRunner.Handle handle = currentTool;
            if (handle != null) {
                handle.cancel();
            }
        }

        void attach(BundledToolRunner.Handle handle) {
            currentTool = handle;
            if (handle != null && cancelled.get()) {
                handle.cancel();
            }
        }

        void clear() {
            currentTool = null;
        }
    }

    /** Thrown when the user cancels; the dialog treats it as a normal, non-error outcome. */
    public static final class CancelledException extends Exception {
        public CancelledException(String message) {
            super(message);
        }
    }

    private FamilyIdentificationService() {
    }

    /**
     * Runs the identification step.
     *
     * @param workspace temporary directory that receives every artefact of this run; nothing is
     *                  written into the genome database until the user saves a gene set
     */
    public static IdentificationResult run(IdentificationRequest request, File workspace,
                                          Control control, Progress progress) throws Exception {
        if (request == null || request.getSpecies() == null) {
            throw new IllegalArgumentException("A genome is required.");
        }
        FamilySeed seed = request.getSeed();
        if (seed == null || !seed.isUsable()) {
            throw new IllegalArgumentException("No usable seed was prepared.");
        }
        Control effectiveControl = control == null ? new Control() : control;
        Progress effectiveProgress = progress == null ? text -> { } : progress;

        SpeciesInfo species = request.getSpecies();
        String familyName = GeneFamilyStorage.sanitizeFamilyName(request.getFamilyName());

        IdentificationResult result = new IdentificationResult();
        result.setFamilyName(familyName);
        result.setSeedSequenceCount(seed.getSeedSequenceCount());
        for (String warning : seed.getWarnings()) {
            result.addWarning(warning);
        }

        if (workspace == null) {
            throw new IllegalArgumentException("A temporary workspace is required.");
        }
        long startedAt = System.currentTimeMillis();
        String runId = GeneFamilyStorage.newRunId();
        result.setRunId(runId);
        File runDirectory = GeneFamilyStorage.runDirectory(workspace, runId);
        result.setRunDirectory(runDirectory);

        FamilyRunMetadata metadata = new FamilyRunMetadata();
        metadata.addHeader("Family", familyName);
        metadata.addHeader("Genome", species.getDisplayName());
        metadata.addHeader("Run id", runId);
        metadata.addHeader("Started", new Date(startedAt).toString());
        metadata.addHeader("Seed sequences", seed.getSequenceSource().getLabel()
            + " (" + seed.getSeedSequenceCount() + ")");
        metadata.addHeader("Family model", seed.getModelSource().getLabel()
            + (seed.getModelDescription().isEmpty() ? "" : " - " + seed.getModelDescription()));
        metadata.addHeader("Search plan", seed.describe());
        if (!seed.getAccession().isEmpty()) {
            metadata.addHeader("Model accession", seed.getAccession());
        }
        metadata.addInput("Profile HMM", seed.getHmmFile());
        metadata.addInput("Seed proteins", seed.getSeedPeptideFile());
        metadata.addInput("Search proteome", request.getProteinQueryFile());
        metadata.addParameter("Threads", String.valueOf(request.getThreads()));
        for (String line : request.describeThresholds().split("\\r?\\n")) {
            if (!line.trim().isEmpty()) {
                metadata.addParameter("Filter", line.trim());
            }
        }
        for (String warning : seed.getWarnings()) {
            metadata.addNote(warning);
        }

        try {
            // ---------------------------------------------------------- profile search
            List<HmmDomainHit> hmmHits = new ArrayList<>();
            boolean hmmEvalueEnforced = false;
            if (seed.hasHmm()) {
                checkCancelled(effectiveControl);
                effectiveProgress.message("Searching with the profile HMM...");
                metadata.addTool("hmmsearch", BundledToolLocator.findExecutable("hmmsearch"), null);
                HmmSearchRunner.Outcome outcome = HmmSearchRunner.run(
                    seed.getHmmFile(), request.getProteinQueryFile(), runDirectory, request,
                    effectiveProgress::message, effectiveControl::attach);
                effectiveControl.clear();
                hmmHits = HmmDomtblParser.parse(outcome.getDomtblFile());
                hmmEvalueEnforced = !outcome.isUsedModelCutoffs();
                metadata.addParameter("hmmsearch cutoffs", outcome.getCutoffDescription());
                metadata.addTiming("hmmsearch", outcome.getElapsedMillis());
                for (String message : outcome.getMessages()) {
                    metadata.addNote(message);
                    result.addWarning(message);
                }
                result.setHmmSearchTable(outcome.getDomtblFile());
                result.setHmmSearchLog(outcome.getLogFile());
                effectiveProgress.message("hmmsearch reported " + distinctTargets(hmmHits)
                    + " sequence(s) with a family domain.");
            } else {
                metadata.addNote("No profile HMM was available, so HMMER did not run.");
                result.addWarning("HMMER did not run: the seed carries no profile HMM.");
            }

            // ------------------------------------------------------ similarity search
            List<BlastpHit> blastHits = new ArrayList<>();
            if (request.canRunBlast()) {
                checkCancelled(effectiveControl);
                effectiveProgress.message("Preparing the protein database...");
                File database = resolveProteinDatabase(species, request.getProteinQueryFile(),
                    effectiveProgress, metadata);
                metadata.addTool("blastp", BundledToolLocator.findExecutable("blastp"), null);
                effectiveProgress.message("Searching with the seed proteins...");
                BlastpRunner.Outcome outcome = BlastpRunner.run(
                    seed.getSeedPeptideFile(), database, runDirectory, request.getThreads(),
                    request.getBlastEvalue(), request.getBlastMaxTargets(),
                    effectiveProgress::message, effectiveControl::attach);
                effectiveControl.clear();
                blastHits = outcome.getHits();
                metadata.addParameter("blastp command", outcome.getCommandLine());
                metadata.addTiming("blastp", outcome.getElapsedMillis());
                result.setBlastTable(outcome.getTable());
                effectiveProgress.message("blastp reported " + blastHits.size() + " hit(s).");
            } else {
                metadata.addNote("BLASTP did not run: the seed carries no protein sequences.");
                result.addWarning("BLASTP did not run: the seed carries no protein sequences, "
                    + "so the family may be incomplete. Use a Pfam accession or supply seed "
                    + "proteins to enable both channels.");
            }

            checkCancelled(effectiveControl);

            // ------------------------------------------------------------- merge
            effectiveProgress.message("Applying thresholds and merging the two channels...");
            CandidateMerger.MergeOutcome merged = CandidateMerger.merge(hmmHits, blastHits, request,
                hmmEvalueEnforced);
            for (String note : merged.getNotes()) {
                result.addWarning(note);
                metadata.addNote(note);
            }
            metadata.addParameter("HMMER sequences", String.valueOf(merged.getHmmTargets()));
            metadata.addParameter("HMMER sequences passing filters",
                String.valueOf(merged.getHmmPassing()));
            metadata.addParameter("BLASTP sequences", String.valueOf(merged.getBlastTargets()));
            metadata.addParameter("BLASTP sequences passing filters",
                String.valueOf(merged.getBlastPassing()));
            result.setHmmHitCount(merged.getHmmTargets());
            result.setBlastHitCount(merged.getBlastTargets());
            result.setMergedCandidateCount(merged.getCandidates().size());
            for (FamilyCandidate candidate : merged.getCandidates()) {
                result.addCandidate(candidate);
            }

            // -------------------------------------------------- gene / coordinate mapping
            effectiveProgress.message("Mapping hits to genes and coordinates...");
            try {
                FamilyAnnotationIndex index = FamilyAnnotationIndex.load(species);
                MemberResolver.Resolution resolution = MemberResolver.annotate(
                    new ArrayList<>(result.getCandidates()), index);
                metadata.addParameter("Annotation index", index.describe());
                metadata.addParameter("Identifier mapping", resolution.summary());
                for (String note : resolution.getNotes()) {
                    result.addWarning(note);
                    metadata.addNote(note);
                }
                effectiveProgress.message("Mapped " + resolution.getResolved() + " hit(s) to genes.");
            } catch (IOException ex) {
                String note = "Hits could not be mapped to genes: " + ex.getMessage();
                result.addWarning(note);
                metadata.addNote(note);
                logger.log(Level.WARNING, "Annotation mapping failed", ex);
            }

            checkCancelled(effectiveControl);

            // ------------------------------------------------------------- outputs
            writeMemberOutputs(result, result.getCandidates());

            File metadataFile = new File(runDirectory, "run-metadata.txt");
            metadata.addTiming("total", System.currentTimeMillis() - startedAt);
            metadata.write(metadataFile);
            result.setRunMetadataFile(metadataFile);

            result.setElapsedMillis(System.currentTimeMillis() - startedAt);
            effectiveProgress.message("Finished: " + result.getSelectedCount() + " member(s) in "
                + Math.round(result.getElapsedMillis() / 1000.0) + " s.");
            return result;
        } finally {
            effectiveControl.clear();
        }
    }

    /**
     * Writes (or rewrites) the candidate table, the member table and the gene-set file.
     *
     * <p>Called again by the dialog after the user ticks or unticks candidates, so what is on
     * disk always matches what is on screen.</p>
     */
    public static void writeMemberOutputs(IdentificationResult result,
                                          List<FamilyCandidate> candidates) throws IOException {
        File runDirectory = result.getRunDirectory();
        if (runDirectory == null) {
            throw new IOException("The run directory is unknown.");
        }
        File mergedTable = new File(runDirectory, "candidates.merged.tsv");
        File memberTable = new File(runDirectory, "members.tsv");
        File geneSetFile = new File(runDirectory, "members.gene.txt");

        writeTable(mergedTable, "all candidates", candidates);
        List<FamilyCandidate> selected = new ArrayList<>();
        for (FamilyCandidate candidate : candidates) {
            if (candidate.isSelected()) {
                selected.add(candidate);
            }
        }
        writeTable(memberTable, "selected members", selected);
        writeGeneSet(geneSetFile, selected);

        result.setMergedTable(mergedTable);
        result.setMemberTable(memberTable);
        result.setMemberGeneSetFile(geneSetFile);
        result.setMergedCandidateCount(candidates.size());
    }

    /**
     * Copies the run's gene set into the genome's {@code GeneSet} folder so every other module
     * can pick the family up. Overwrites an existing set of the same name.
     */
    public static File publishGeneSet(SpeciesInfo species, String familyName,
                                      IdentificationResult result) throws IOException {
        File source = result.getMemberGeneSetFile();
        if (source == null || !source.isFile()) {
            throw new IOException("The member gene set has not been written yet.");
        }
        File geneSetDir = species.getGeneSetDir();
        if (geneSetDir == null) {
            throw new IOException("The genome has no GeneSet directory.");
        }
        if (!geneSetDir.isDirectory() && !geneSetDir.mkdirs()) {
            throw new IOException("Could not create the GeneSet directory: "
                + geneSetDir.getAbsolutePath());
        }
        String name = GeneFamilyStorage.sanitizeFamilyName(familyName);
        File target = new File(geneSetDir, name + GeneSetSupport.GENE_SET_SUFFIX);
        java.nio.file.Files.copy(source.toPath(), target.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    // ------------------------------------------------------------------ helpers

    private static void writeTable(File target, String title, List<FamilyCandidate> candidates)
            throws IOException {
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(target))) {
            writer.write("# " + title + " (" + candidates.size() + ")");
            writer.newLine();
            writer.write("transcript_id\thit_id\tevidence\tgene_id\tchromosome\tstart\tend\t"
                + "hmm_full_evalue\thmm_score\tdomain_count\tdomain_coverage\tmodel_length\t"
                + "blast_identity\tblast_query_coverage\tblast_evalue\tblast_bitscore\t"
                + "selected\tnote");
            writer.newLine();
            for (FamilyCandidate candidate : candidates) {
                HmmDomainHit domain = candidate.getBestDomain();
                BlastpHit blast = candidate.getBestBlast();
                writer.write(nz(candidate.getTranscriptId()));
                writer.write('\t');
                writer.write(nz(candidate.getRawHitId()));
                writer.write('\t');
                writer.write(candidate.getEvidence().getLabel());
                writer.write('\t');
                writer.write(nz(candidate.getGeneId()));
                writer.write('\t');
                writer.write(nz(candidate.getChromosome()));
                writer.write('\t');
                writer.write(candidate.hasCoordinate() ? String.valueOf(candidate.getStart()) : "");
                writer.write('\t');
                writer.write(candidate.hasCoordinate() ? String.valueOf(candidate.getEnd()) : "");
                writer.write('\t');
                writer.write(domain == null ? "" : formatDouble(domain.getFullEvalue()));
                writer.write('\t');
                writer.write(domain == null ? "" : formatDouble(domain.getFullScore()));
                writer.write('\t');
                writer.write(domain == null ? "" : String.valueOf(candidate.getDomainCount()));
                writer.write('\t');
                writer.write(domain == null ? "" : formatDouble(candidate.getDomainCoverage()));
                writer.write('\t');
                writer.write(domain == null ? "" : String.valueOf(domain.getQueryLength()));
                writer.write('\t');
                writer.write(blast == null ? "" : formatDouble(blast.getPercentIdentity()));
                writer.write('\t');
                writer.write(blast == null ? "" : formatDouble(candidate.getBlastQueryCoverage()));
                writer.write('\t');
                writer.write(blast == null ? "" : formatDouble(blast.getEvalue()));
                writer.write('\t');
                writer.write(blast == null ? "" : formatDouble(blast.getBitScore()));
                writer.write('\t');
                writer.write(candidate.isSelected() ? "yes" : "no");
                writer.write('\t');
                writer.write(nz(candidate.getNote()));
                writer.newLine();
            }
        }
    }

    private static void writeGeneSet(File target, List<FamilyCandidate> selected)
            throws IOException {
        Set<String> seen = new LinkedHashSet<>();
        List<GeneSetSupport.Entry> entries = new ArrayList<>();
        int line = 1;
        for (FamilyCandidate candidate : selected) {
            String id = candidate.getTranscriptId();
            if (id == null || id.trim().isEmpty() || !seen.add(id)) {
                continue;
            }
            entries.add(new GeneSetSupport.Entry(id, candidate.getChromosome(),
                candidate.getStart(), candidate.getEnd(), line++));
        }
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        GeneSetSupport.writeEntries(target, entries);
    }

    /**
     * Protein database for the searches.
     *
     * <p>It lives in the space-free resource cache rather than in the genome folder: the genome
     * folder is named after the species and therefore contains a space, and {@code makeblastdb}
     * splits its own command line on whitespace. One database per genome is built once and reused
     * by every later family run.</p>
     *
     * <p>Which protein set the database was built from is recorded beside it. The previous
     * up-to-date test compared the database index against the protein file's timestamp, which
     * silently reused the "one protein per gene" database after the user switched to "all
     * proteins" — the older file passed the test, and the search then ran against the wrong
     * sequences without any error.</p>
     */
    private static File resolveProteinDatabase(SpeciesInfo species, File proteinFile,
                                               Progress progress, FamilyRunMetadata metadata) {
        File cache = GeneFamilyStorage.blastCacheDirectory(species);
        File base = new File(cache, BlastpRunner.DATABASE_BASE_NAME);
        File pin = new File(cache, BlastpRunner.DATABASE_BASE_NAME + ".pin");
        File stampFile = new File(cache, DATABASE_STAMP_NAME);
        String wanted = proteinStamp(proteinFile);
        boolean upToDate = pin.isFile() && wanted != null && wanted.equals(readStamp(stampFile));
        if (upToDate) {
            metadata.addParameter("Protein database", base.getAbsolutePath()
                + " (reused; source " + proteinFile.getName() + ")");
            return base;
        }
        try {
            File database = BlastpRunner.buildDatabase(proteinFile,
                BlastpRunner.DATABASE_BASE_NAME, cache,
                progress == null ? null : progress::message);
            writeStamp(stampFile, wanted);
            metadata.addParameter("Protein database", database.getAbsolutePath()
                + " (built now from " + (proteinFile == null ? "?" : proteinFile.getName()) + ")");
            return database;
        } catch (Exception ex) {
            logger.log(Level.SEVERE, "Could not build a protein database", ex);
            throw new IllegalStateException("Could not prepare a protein BLAST database: "
                + ex.getMessage(), ex);
        }
    }

    /** Identity of the protein set a database was built from: name, size and modification time. */
    private static String proteinStamp(File proteinFile) {
        if (proteinFile == null || !proteinFile.isFile()) {
            return null;
        }
        return proteinFile.getName() + "\t" + proteinFile.length() + "\t"
            + proteinFile.lastModified();
    }

    private static void writeStamp(File target, String stamp) {
        if (target == null || stamp == null) {
            return;
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(target))) {
            writer.write(stamp);
            writer.newLine();
        } catch (IOException ex) {
            logger.log(Level.FINE, "Could not record the BLAST database stamp", ex);
        }
    }

    private static String readStamp(File source) {
        if (source == null || !source.isFile()) {
            return null;
        }
        try (BufferedReader reader = new BufferedReader(new FileReader(source))) {
            String line = reader.readLine();
            return line == null ? null : line.trim();
        } catch (IOException ex) {
            return null;
        }
    }

    private static int distinctTargets(List<HmmDomainHit> hits) {
        Set<String> ids = new LinkedHashSet<>();
        for (HmmDomainHit hit : hits) {
            ids.add(hit.getTargetId());
        }
        return ids.size();
    }

    private static void checkCancelled(Control control) throws CancelledException {
        if (control != null && control.isCancelled()) {
            throw new CancelledException("The run was cancelled.");
        }
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }

    private static String formatDouble(double value) {
        if (Double.isNaN(value)) {
            return "";
        }
        if (value == 0.0) {
            return "0";
        }
        double abs = Math.abs(value);
        if (abs < 1e-3 || abs >= 1e6) {
            return String.format("%.2e", value);
        }
        return String.format("%.4f", value);
    }
}
