package simplegenomehub.genefamily.model;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Outcome of one identification run: the merged candidates plus where every artefact lives. */
public final class IdentificationResult {

    private String familyName = "";
    private String runId = "";
    private File runDirectory;

    private int seedSequenceCount;
    private int hmmHitCount;
    private int blastHitCount;
    private int mergedCandidateCount;

    private File hmmSearchTable;
    private File hmmSearchLog;
    private File blastTable;
    private File mergedTable;
    private File memberTable;
    private File memberGeneSetFile;
    private File runMetadataFile;

    private long elapsedMillis;

    private final List<FamilyCandidate> candidates = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final List<String> log = new ArrayList<>();

    public String getFamilyName() {
        return familyName;
    }

    public void setFamilyName(String value) {
        this.familyName = value == null ? "" : value;
    }

    public String getRunId() {
        return runId;
    }

    public void setRunId(String value) {
        this.runId = value == null ? "" : value;
    }

    public File getRunDirectory() {
        return runDirectory;
    }

    public void setRunDirectory(File value) {
        this.runDirectory = value;
    }

    public int getSeedSequenceCount() {
        return seedSequenceCount;
    }

    public void setSeedSequenceCount(int value) {
        this.seedSequenceCount = value;
    }

    public int getHmmHitCount() {
        return hmmHitCount;
    }

    public void setHmmHitCount(int value) {
        this.hmmHitCount = value;
    }

    public int getBlastHitCount() {
        return blastHitCount;
    }

    public void setBlastHitCount(int value) {
        this.blastHitCount = value;
    }

    public int getMergedCandidateCount() {
        return mergedCandidateCount;
    }

    public void setMergedCandidateCount(int value) {
        this.mergedCandidateCount = value;
    }

    /** Number of candidates the user left ticked. */
    public int getSelectedCount() {
        int count = 0;
        for (FamilyCandidate candidate : candidates) {
            if (candidate.isSelected()) {
                count++;
            }
        }
        return count;
    }

    public File getHmmSearchTable() {
        return hmmSearchTable;
    }

    public void setHmmSearchTable(File value) {
        this.hmmSearchTable = value;
    }

    public File getHmmSearchLog() {
        return hmmSearchLog;
    }

    public void setHmmSearchLog(File value) {
        this.hmmSearchLog = value;
    }

    public File getBlastTable() {
        return blastTable;
    }

    public void setBlastTable(File value) {
        this.blastTable = value;
    }

    public File getMergedTable() {
        return mergedTable;
    }

    public void setMergedTable(File value) {
        this.mergedTable = value;
    }

    public File getMemberTable() {
        return memberTable;
    }

    public void setMemberTable(File value) {
        this.memberTable = value;
    }

    public File getMemberGeneSetFile() {
        return memberGeneSetFile;
    }

    public void setMemberGeneSetFile(File value) {
        this.memberGeneSetFile = value;
    }

    public File getRunMetadataFile() {
        return runMetadataFile;
    }

    public void setRunMetadataFile(File value) {
        this.runMetadataFile = value;
    }

    public long getElapsedMillis() {
        return elapsedMillis;
    }

    public void setElapsedMillis(long value) {
        this.elapsedMillis = value;
    }

    public List<FamilyCandidate> getCandidates() {
        return Collections.unmodifiableList(candidates);
    }

    public void addCandidate(FamilyCandidate candidate) {
        if (candidate != null) {
            candidates.add(candidate);
        }
    }

    public void clearCandidates() {
        candidates.clear();
    }

    public List<String> getWarnings() {
        return Collections.unmodifiableList(warnings);
    }

    public void addWarning(String warning) {
        if (warning != null && !warning.trim().isEmpty()) {
            warnings.add(warning.trim());
        }
    }

    public List<String> getLog() {
        return Collections.unmodifiableList(log);
    }

    public void addLog(String line) {
        if (line != null) {
            log.add(line);
        }
    }
}
