package simplegenomehub.genefamily.identify;

import simplegenomehub.genefamily.model.HmmDomainHit;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Parser for the {@code hmmsearch --domtblout} table.
 *
 * <p>The format is a whitespace-separated table with 22 fixed columns per domain hit and a
 * free-text description at the end. Rows starting with {@code #} are comments and are
 * skipped; malformed rows are skipped individually so a partially truncated file still
 * yields everything before the truncation point.</p>
 *
 * <p>Column layout (1-based, per the HMMER user guide):</p>
 * <pre>
 * 1 target name      2 target accession  3 tlen
 * 4 query name       5 query accession   6 qlen
 * 7 full seq E-value 8 full seq score    9 full seq bias
 * 10 domain index   11 domain count     12 c-E-value   13 i-E-value
 * 14 domain score   15 domain bias      16 hmm from    17 hmm to
 * 18 ali from       19 ali to          20 env from     21 env to     22 accuracy
 * </pre>
 */
public final class HmmDomtblParser {

    private static final Logger logger = Logger.getLogger(HmmDomtblParser.class.getName());
    private static final int MIN_COLUMNS = 22;

    private HmmDomtblParser() {
    }

    public static List<HmmDomainHit> parse(File domtblFile) throws IOException {
        List<HmmDomainHit> hits = new ArrayList<>();
        if (domtblFile == null || !domtblFile.isFile()) {
            return hits;
        }
        int skipped = 0;
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(domtblFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                String[] columns = line.trim().split("\\s+");
                if (columns.length < MIN_COLUMNS) {
                    skipped++;
                    continue;
                }
                try {
                    HmmDomainHit.Builder builder = new HmmDomainHit.Builder()
                        .targetName(columns[0])
                        .targetAccession(columns[1])
                        .targetLength(parseInt(columns[2]))
                        .queryName(columns[3])
                        .queryAccession(columns[4])
                        .queryLength(parseInt(columns[5]))
                        .fullEvalue(parseDouble(columns[6]))
                        .fullScore(parseDouble(columns[7]))
                        .domainIndex(parseInt(columns[9]))
                        .domainCount(parseInt(columns[10]))
                        .conditionalEvalue(parseDouble(columns[11]))
                        .independentEvalue(parseDouble(columns[12]))
                        .domainScore(parseDouble(columns[13]))
                        .hmmFrom(parseInt(columns[15]))
                        .hmmTo(parseInt(columns[16]))
                        .alignmentFrom(parseInt(columns[17]))
                        .alignmentTo(parseInt(columns[18]))
                        .envelopeFrom(parseInt(columns[19]))
                        .envelopeTo(parseInt(columns[20]));
                    hits.add(builder.build());
                } catch (RuntimeException ex) {
                    skipped++;
                }
            }
        }
        if (skipped > 0) {
            logger.log(Level.FINE, "Skipped " + skipped + " malformed domtblout rows");
        }
        return hits;
    }

    /** Targets named in the table, in first-seen order. */
    public static List<String> targetOrder(List<HmmDomainHit> hits) {
        List<String> order = new ArrayList<>();
        for (HmmDomainHit hit : hits) {
            String id = hit.getTargetId();
            if (!id.isEmpty() && !order.contains(id)) {
                order.add(id);
            }
        }
        return order;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static double parseDouble(String value) {
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }
}
