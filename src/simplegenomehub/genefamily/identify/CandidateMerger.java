package simplegenomehub.genefamily.identify;

import simplegenomehub.genefamily.model.BlastpHit;
import simplegenomehub.genefamily.model.FamilyCandidate;
import simplegenomehub.genefamily.model.HmmDomainHit;
import simplegenomehub.genefamily.model.IdentificationRequest;
import simplegenomehub.util.fileio.SequenceIdNormalizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Applies the thresholds and combines the two search channels into one candidate list.
 *
 * <p>Both channels are always evaluated when they could run — completeness matters more than
 * a shorter wait — and every candidate keeps the evidence it came from, so the table can show
 * which channel found it and the saved gene set can be trimmed by hand.</p>
 */
public final class CandidateMerger {

    /** Merge result plus per-channel counts, for the status bar and the metadata file. */
    public static final class MergeOutcome {
        private final List<FamilyCandidate> candidates;
        private final int hmmTargets;
        private final int blastTargets;
        private final int hmmPassing;
        private final int blastPassing;
        private final List<String> notes;

        MergeOutcome(List<FamilyCandidate> candidates, int hmmTargets, int blastTargets,
                     int hmmPassing, int blastPassing, List<String> notes) {
            this.candidates = candidates;
            this.hmmTargets = hmmTargets;
            this.blastTargets = blastTargets;
            this.hmmPassing = hmmPassing;
            this.blastPassing = blastPassing;
            this.notes = notes;
        }

        public List<FamilyCandidate> getCandidates() {
            return candidates;
        }

        public int getHmmTargets() {
            return hmmTargets;
        }

        public int getBlastTargets() {
            return blastTargets;
        }

        public int getHmmPassing() {
            return hmmPassing;
        }

        public int getBlastPassing() {
            return blastPassing;
        }

        public List<String> getNotes() {
            return notes;
        }
    }

    private CandidateMerger() {
    }

    public static MergeOutcome merge(List<HmmDomainHit> hmmHits, List<BlastpHit> blastHits,
                                     IdentificationRequest request) {
        return merge(hmmHits, blastHits, request,
            request.getCutoffMode() == IdentificationRequest.CutoffMode.EVALUE);
    }

    /**
     * @param hmmEvalueEnforced true when the HMMER run used an explicit E-value (either as
     *                          requested or because the installed HMMER rejected --cut_tc),
     *                          in which case the same E-value is applied again here
     */
    public static MergeOutcome merge(List<HmmDomainHit> hmmHits, List<BlastpHit> blastHits,
                                     IdentificationRequest request, boolean hmmEvalueEnforced) {
        List<String> notes = new ArrayList<>();

        Map<String, List<HmmDomainHit>> hmmByTarget = groupHmm(hmmHits);
        Map<String, List<BlastpHit>> blastByTarget = groupBlast(blastHits);

        Map<String, FamilyCandidate> passingHmm = new LinkedHashMap<>();
        int hmmPassing = 0;
        for (Map.Entry<String, List<HmmDomainHit>> entry : hmmByTarget.entrySet()) {
            HmmDomainHit best = pickBestDomain(entry.getValue());
            if (best == null || !passesHmmFilters(best, entry.getValue(), request, hmmEvalueEnforced)) {
                continue;
            }
            hmmPassing++;
            FamilyCandidate candidate = new FamilyCandidate(entry.getKey(), best.getTargetName(),
                true, false);
            candidate.setBestDomain(best);
            candidate.setDomainCount(entry.getValue().size());
            passingHmm.put(entry.getKey(), candidate);
        }

        Map<String, FamilyCandidate> passingBlast = new LinkedHashMap<>();
        int blastPassing = 0;
        for (Map.Entry<String, List<BlastpHit>> entry : blastByTarget.entrySet()) {
            BlastpHit best = pickBestBlast(entry.getValue());
            if (best == null || !passesBlastFilters(best, request)) {
                continue;
            }
            blastPassing++;
            FamilyCandidate candidate = new FamilyCandidate(entry.getKey(),
                best.getSubjectId(), false, true);
            candidate.setBestBlast(best);
            candidate.setBlastHitCount(entry.getValue().size());
            passingBlast.put(entry.getKey(), candidate);
        }

        List<FamilyCandidate> merged;
        switch (request.getMergeMode()) {
            case INTERSECTION:
                merged = intersect(passingHmm, passingBlast);
                break;
            case HMMER_ONLY:
                merged = new ArrayList<>(passingHmm.values());
                break;
            case BLASTP_ONLY:
                merged = new ArrayList<>(passingBlast.values());
                break;
            case UNION:
            default:
                merged = union(passingHmm, passingBlast);
                break;
        }

        if (passingHmm.isEmpty() && !hmmByTarget.isEmpty()) {
            notes.add("hmmsearch reported " + hmmByTarget.size()
                + " sequence(s) but none passed the domain filters.");
        }
        if (passingBlast.isEmpty() && !blastByTarget.isEmpty()) {
            notes.add("blastp reported " + blastByTarget.size()
                + " sequence(s) but none passed the identity/coverage filters.");
        }
        if (hmmByTarget.isEmpty() && !hmmHits.isEmpty()) {
            notes.add("hmmsearch hits could not be mapped to identifiers.");
        }

        merged.sort(defaultOrder());
        return new MergeOutcome(merged, hmmByTarget.size(), blastByTarget.size(),
            hmmPassing, blastPassing, notes);
    }

    /** Evidence strength first (both channels, then HMMER, then BLASTP), then significance. */
    public static Comparator<FamilyCandidate> defaultOrder() {
        return (left, right) -> {
            int evidence = Integer.compare(evidenceRank(right), evidenceRank(left));
            if (evidence != 0) {
                return evidence;
            }
            int evalue = Double.compare(left.getSortEvalue(), right.getSortEvalue());
            if (evalue != 0) {
                return evalue;
            }
            return left.getTranscriptId().compareTo(right.getTranscriptId());
        };
    }

    private static int evidenceRank(FamilyCandidate candidate) {
        if (candidate.isFromHmm() && candidate.isFromBlast()) {
            return 2;
        }
        return candidate.isFromHmm() ? 1 : 0;
    }

    private static List<FamilyCandidate> union(Map<String, FamilyCandidate> hmm,
                                               Map<String, FamilyCandidate> blast) {
        Map<String, FamilyCandidate> combined = new LinkedHashMap<>();
        Set<String> order = new LinkedHashSet<>();
        order.addAll(hmm.keySet());
        order.addAll(blast.keySet());
        for (String id : order) {
            FamilyCandidate fromHmm = hmm.get(id);
            FamilyCandidate fromBlast = blast.get(id);
            if (fromHmm != null && fromBlast != null) {
                FamilyCandidate combinedCandidate = new FamilyCandidate(id,
                    fromHmm.getRawHitId(), true, true);
                combinedCandidate.setBestDomain(fromHmm.getBestDomain());
                combinedCandidate.setDomainCount(fromHmm.getDomainCount());
                combinedCandidate.setBestBlast(fromBlast.getBestBlast());
                combinedCandidate.setBlastHitCount(fromBlast.getBlastHitCount());
                combined.put(id, combinedCandidate);
            } else {
                combined.put(id, fromHmm != null ? fromHmm : fromBlast);
            }
        }
        return new ArrayList<>(combined.values());
    }

    private static List<FamilyCandidate> intersect(Map<String, FamilyCandidate> hmm,
                                                   Map<String, FamilyCandidate> blast) {
        List<FamilyCandidate> result = new ArrayList<>();
        for (Map.Entry<String, FamilyCandidate> entry : hmm.entrySet()) {
            FamilyCandidate fromBlast = blast.get(entry.getKey());
            if (fromBlast == null) {
                continue;
            }
            FamilyCandidate fromHmm = entry.getValue();
            FamilyCandidate combined = new FamilyCandidate(entry.getKey(),
                fromHmm.getRawHitId(), true, true);
            combined.setBestDomain(fromHmm.getBestDomain());
            combined.setDomainCount(fromHmm.getDomainCount());
            combined.setBestBlast(fromBlast.getBestBlast());
            combined.setBlastHitCount(fromBlast.getBlastHitCount());
            result.add(combined);
        }
        return result;
    }

    private static boolean passesHmmFilters(HmmDomainHit best, List<HmmDomainHit> allDomains,
                                            IdentificationRequest request,
                                            boolean hmmEvalueEnforced) {
        if (hmmEvalueEnforced) {
            double evalue = best.getFullEvalue();
            if (!Double.isNaN(evalue) && evalue > request.getHmmEvalue()) {
                return false;
            }
        }
        double coverage = maxDomainCoverage(allDomains);
        if (coverage > 0.0 && coverage < request.getMinDomainCoverage()) {
            return false;
        }
        if (request.isRequireCompleteDomain()) {
            boolean complete = false;
            for (HmmDomainHit domain : allDomains) {
                if (domain.isCompletelyCovered()) {
                    complete = true;
                    break;
                }
            }
            if (!complete) {
                return false;
            }
        }
        return true;
    }

    private static boolean passesBlastFilters(BlastpHit best, IdentificationRequest request) {
        if (!Double.isNaN(best.getEvalue()) && best.getEvalue() > request.getBlastEvalue()) {
            return false;
        }
        if (best.getPercentIdentity() < request.getBlastMinIdentity()) {
            return false;
        }
        double coverage = best.getQueryCoverage();
        return !(coverage > 0.0 && coverage < request.getBlastMinQueryCoverage());
    }

    private static double maxDomainCoverage(List<HmmDomainHit> domains) {
        double max = 0.0;
        for (HmmDomainHit domain : domains) {
            max = Math.max(max, domain.getProfileCoverage());
        }
        return max;
    }

    private static HmmDomainHit pickBestDomain(List<HmmDomainHit> domains) {
        HmmDomainHit best = null;
        for (HmmDomainHit domain : domains) {
            if (best == null) {
                best = domain;
                continue;
            }
            double bestE = Double.isNaN(best.getFullEvalue()) ? Double.MAX_VALUE : best.getFullEvalue();
            double currentE = Double.isNaN(domain.getFullEvalue())
                ? Double.MAX_VALUE : domain.getFullEvalue();
            if (currentE < bestE) {
                best = domain;
            } else if (currentE == bestE && domain.getFullScore() > best.getFullScore()) {
                best = domain;
            }
        }
        return best;
    }

    private static BlastpHit pickBestBlast(List<BlastpHit> hits) {
        BlastpHit best = null;
        for (BlastpHit hit : hits) {
            if (best == null) {
                best = hit;
                continue;
            }
            if (hit.getBitScore() > best.getBitScore()) {
                best = hit;
            } else if (hit.getBitScore() == best.getBitScore()
                && hit.getPercentIdentity() > best.getPercentIdentity()) {
                best = hit;
            }
        }
        return best;
    }

    private static Map<String, List<HmmDomainHit>> groupHmm(List<HmmDomainHit> hits) {
        Map<String, List<HmmDomainHit>> grouped = new LinkedHashMap<>();
        if (hits == null) {
            return grouped;
        }
        for (HmmDomainHit hit : hits) {
            String id = SequenceIdNormalizer.stripCommonSuffix(hit.getTargetId());
            if (id.isEmpty()) {
                continue;
            }
            grouped.computeIfAbsent(id, key -> new ArrayList<>()).add(hit);
        }
        return grouped;
    }

    private static Map<String, List<BlastpHit>> groupBlast(List<BlastpHit> hits) {
        Map<String, List<BlastpHit>> grouped = new LinkedHashMap<>();
        if (hits == null) {
            return grouped;
        }
        for (BlastpHit hit : hits) {
            String id = SequenceIdNormalizer.stripCommonSuffix(hit.getSubjectTranscriptId());
            if (id.isEmpty()) {
                continue;
            }
            grouped.computeIfAbsent(id, key -> new ArrayList<>()).add(hit);
        }
        return grouped;
    }

    /** Empty list helper used by tests and by callers that only have one channel. */
    public static List<BlastpHit> noBlastHits() {
        return Collections.emptyList();
    }
}
