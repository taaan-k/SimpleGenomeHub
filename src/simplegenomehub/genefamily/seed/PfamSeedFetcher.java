package simplegenomehub.genefamily.seed;

import simplegenomehub.genefamily.GeneFamilyStorage;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;

/**
 * Downloads a Pfam family model and its seed alignment from InterPro.
 *
 * <p>InterPro is the current home of Pfam, and it exposes both artefacts as simple GET
 * endpoints:</p>
 *
 * <pre>
 * https://www.ebi.ac.uk/interpro/wwwapi/entry/pfam/PF04755?annotation=hmm
 * https://www.ebi.ac.uk/interpro/wwwapi/entry/pfam/PF04755?annotation=alignment:seed
 * </pre>
 *
 * <p>The first returns the profile HMM gzipped, the second the Stockholm seed alignment,
 * which also carries the family name, its version and the GA/TC cut-offs — so no JSON
 * parsing is needed to describe the family.</p>
 *
 * <p>Everything is cached per accession under {@code <data root>/_resources/pfam/} and
 * shared by every genome and family, which is what makes a re-run work offline.</p>
 */
public final class PfamSeedFetcher {

    private static final Logger logger = Logger.getLogger(PfamSeedFetcher.class.getName());

    public static final String HMM_ENDPOINT =
        "https://www.ebi.ac.uk/interpro/wwwapi/entry/pfam/%s?annotation=hmm";
    public static final String SEED_ENDPOINT =
        "https://www.ebi.ac.uk/interpro/wwwapi/entry/pfam/%s?annotation=alignment:seed";

    private static final int CONNECT_TIMEOUT_MS = 20_000;
    private static final int READ_TIMEOUT_MS = 120_000;
    private static final String USER_AGENT = "SimpleGenomeHub (gene family module)";
    private static final DateTimeFormatter STAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** What the family is called and which reliability cut-offs its model carries. */
    public static final class PfamFamilyInfo {
        private String accession = "";
        private String entryId = "";
        private String description = "";
        private String gatherCutoff = "";
        private String trustedCutoff = "";
        private String noiseCutoff = "";
        private int seedSequenceCount;

        public String getAccession() {
            return accession;
        }

        public String getEntryId() {
            return entryId;
        }

        public String getDescription() {
            return description;
        }

        public String getGatherCutoff() {
            return gatherCutoff;
        }

        public String getTrustedCutoff() {
            return trustedCutoff;
        }

        public String getNoiseCutoff() {
            return noiseCutoff;
        }

        public int getSeedSequenceCount() {
            return seedSequenceCount;
        }

        /** "PAP_fibrillin (PF04755.20)" — falls back to the accession alone. */
        public String displayName() {
            String name = !entryId.isEmpty() ? entryId : description;
            if (accession.isEmpty()) {
                return name;
            }
            return name.isEmpty() ? accession : name + " (" + accession + ")";
        }

        /** "GA 22.00 / TC 22.00" summarised for the dialog. */
        public String cutoffSummary() {
            StringBuilder builder = new StringBuilder();
            if (!gatherCutoff.isEmpty()) {
                builder.append("GA ").append(gatherCutoff);
            }
            if (!trustedCutoff.isEmpty()) {
                if (builder.length() > 0) {
                    builder.append(" / ");
                }
                builder.append("TC ").append(trustedCutoff);
            }
            return builder.toString();
        }
    }

    /** Result of one fetch: where the files are plus what they say. */
    public static final class FetchResult {
        private final File hmmFile;
        private final File seedAlignmentFile;
        private final File seedPeptideFile;
        private final PfamFamilyInfo info;
        private final boolean fromCache;
        private final List<String> messages;

        FetchResult(File hmmFile, File seedAlignmentFile, File seedPeptideFile,
                    PfamFamilyInfo info, boolean fromCache, List<String> messages) {
            this.hmmFile = hmmFile;
            this.seedAlignmentFile = seedAlignmentFile;
            this.seedPeptideFile = seedPeptideFile;
            this.info = info;
            this.fromCache = fromCache;
            this.messages = messages == null ? new ArrayList<>() : new ArrayList<>(messages);
        }

        public File getHmmFile() {
            return hmmFile;
        }

        public File getSeedAlignmentFile() {
            return seedAlignmentFile;
        }

        public File getSeedPeptideFile() {
            return seedPeptideFile;
        }

        public PfamFamilyInfo getInfo() {
            return info;
        }

        public boolean isFromCache() {
            return fromCache;
        }

        public List<String> getMessages() {
            return messages;
        }
    }

    private PfamSeedFetcher() {
    }

    /**
     * Resolves one Pfam family, downloading only what is missing.
     *
     * @param accession  {@code PF04755}, {@code pf04755} or {@code PF04755.20}
     * @param forceRefresh redownload even when the cache is complete
     */
    public static FetchResult fetch(String accession, boolean forceRefresh) throws IOException {
        String normalized = GeneFamilyStorage.normalizeAccession(accession);
        if (!isPfamAccession(normalized)) {
            throw new IOException(
                "Not a Pfam accession: \"" + accession + "\". Use the PFxxxxx form "
                    + "(for example PF04755). Integrated InterPro accessions (IPRxxxxxx) are not "
                    + "supported yet.");
        }

        File directory = GeneFamilyStorage.pfamResourceDirectory(normalized);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create the Pfam cache directory: "
                + directory.getAbsolutePath());
        }

        File hmmFile = new File(directory, normalized + ".hmm");
        File seedFile = new File(directory, normalized + ".seed.sto");
        File peptideFile = new File(directory, normalized + ".seed.pep.fa");
        File infoFile = new File(directory, normalized + ".info.txt");

        List<String> messages = new ArrayList<>();
        boolean cacheComplete = hmmFile.isFile() && hmmFile.length() > 0L
            && seedFile.isFile() && seedFile.length() > 0L
            && peptideFile.isFile() && peptideFile.length() > 0L
            && isStockholmText(seedFile)
            && isHmmText(hmmFile);

        if (cacheComplete && !forceRefresh) {
            PfamFamilyInfo cachedInfo = readInfoFile(infoFile, normalized);
            messages.add("Using cached model: " + hmmFile.getAbsolutePath());
            return new FetchResult(hmmFile, seedFile, peptideFile, cachedInfo, true, messages);
        }

        PfamFamilyInfo info = new PfamFamilyInfo();
        info.accession = normalized;

        // 1. Seed alignment: smallest artefact, and it carries the family name and cut-offs.
        boolean seedOk = isStockholmText(seedFile);
        if (!seedOk || forceRefresh) {
            try {
                download(String.format(SEED_ENDPOINT, normalized), seedFile);
                // InterPro may answer with a gzip payload (that is how the HMM endpoint works)
                // or with a gzip transport encoding; either way the bytes must be unpacked
                // before the Stockholm parser can see text.
                if (!isStockholmText(seedFile)) {
                    throw new IOException("the response was not a Stockholm alignment");
                }
                seedOk = true;
                messages.add("Downloaded seed alignment from InterPro.");
            } catch (IOException ex) {
                seedOk = false;
                messages.add("Seed alignment download failed: " + ex.getMessage());
                logger.log(Level.WARNING, "Seed alignment download failed", ex);
                if (seedFile.exists() && !seedFile.delete()) {
                    seedFile.deleteOnExit();
                }
            }
        }

        if (seedOk) {
            try {
                info = parseStockholm(seedFile);
                if (info.accession.isEmpty()) {
                    info.accession = normalized;
                }
            } catch (IOException ex) {
                messages.add("Could not parse the seed alignment: " + ex.getMessage());
            }
            try {
                int written = writeSeedPeptides(seedFile, peptideFile);
                if (written == 0) {
                    messages.add("The seed alignment contained no usable sequences.");
                    peptideFile.delete();
                }
            } catch (IOException ex) {
                messages.add("Could not extract seed peptides: " + ex.getMessage());
            }
        }

        // 2. Profile HMM.
        boolean hmmOk = !forceRefresh && isHmmText(hmmFile);
        if (!hmmOk) {
            File packed = new File(directory, normalized + ".hmm.download");
            try {
                download(String.format(HMM_ENDPOINT, normalized), packed);
                unpackHmm(packed, hmmFile);
                messages.add("Downloaded the profile HMM from InterPro.");
                hmmOk = true;
            } catch (IOException ex) {
                messages.add("HMM download failed: " + ex.getMessage());
                logger.log(Level.WARNING, "HMM download failed", ex);
            } finally {
                if (packed.exists() && !packed.delete()) {
                    packed.deleteOnExit();
                }
            }
        }

        if (!hmmOk && !(peptideFile.isFile() && peptideFile.length() > 0L)) {
            throw new IOException(
                "Neither the HMM nor the seed peptides for " + normalized + " could be obtained. "
                    + String.join(" ", messages)
                    + " If this machine has no network access, choose \"Local HMM file\" instead.");
        }

        writeInfoFile(infoFile, info, messages);
        return new FetchResult(
            hmmOk ? hmmFile : null,
            seedOk ? seedFile : null,
            peptideFile.isFile() ? peptideFile : null,
            info,
            false,
            messages
        );
    }

    public static boolean isPfamAccession(String value) {
        return value != null && value.matches("(?i)^PF\\d{5}$");
    }

    // ------------------------------------------------------------------ HTTP

    private static void download(String urlText, File target) throws IOException {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlText);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "*/*");

            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                String message = readErrorBody(connection);
                throw new IOException("HTTP " + status + " for " + urlText
                    + (message.isEmpty() ? "" : " (" + message + ")"));
            }
            File parent = target.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            try (InputStream input = connection.getInputStream();
                 OutputStream output = new FileOutputStream(target)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) > 0) {
                    output.write(buffer, 0, read);
                }
            }
            if (target.length() == 0L) {
                throw new IOException("Empty response for " + urlText);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readErrorBody(HttpURLConnection connection) {
        try (InputStream stream = connection.getErrorStream()) {
            if (stream == null) {
                return "";
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            int total = 0;
            while ((read = stream.read(chunk)) > 0 && total < 8192) {
                buffer.write(chunk, 0, read);
                total += read;
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {
            return "";
        }
    }

    // -------------------------------------------------------- archive handling

    /**
     * Turns the downloaded payload into a plain HMM file. InterPro may answer with plain
     * gzip, with a gzip'd tar archive, or (rarely) with the text itself; all three are
     * handled and the result is validated.
     */
    private static void unpackHmm(File packed, File target) throws IOException {
        byte[] raw = Files.readAllBytes(packed.toPath());
        byte[] payload = raw;
        if (isGzip(payload)) {
            payload = gunzip(payload);
            if (isGzip(payload)) {
                payload = gunzip(payload);
            }
        }
        if (isTar(payload)) {
            payload = extractFirstFileFromTar(payload);
        }
        String text = new String(payload, StandardCharsets.UTF_8);
        if (!text.contains("HMMER") && !text.contains("HMM ")) {
            String preview = text.length() > 160 ? text.substring(0, 160) : text;
            throw new IOException("The downloaded file is not an HMMER model: " + preview.replace('\n', ' '));
        }
        try (OutputStream output = new FileOutputStream(target)) {
            output.write(payload);
        }
    }

    /**
     * Decompresses a gzip payload in place.
     *
     * <p>Java does not undo a {@code Content-Encoding: gzip} transport encoding, and InterPro
     * also serves some artefacts as gzip files. Sniffing the magic bytes covers both, without
     * having to guess which endpoint does which.</p>
     *
     * @return true when the file actually was compressed
     */
    private static boolean gunzipInPlace(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() < 2) {
            return false;
        }
        byte[] head = new byte[2];
        try (InputStream input = new FileInputStream(file)) {
            if (input.read(head) != 2) {
                return false;
            }
        }
        if (!((head[0] & 0xFF) == 0x1F && (head[1] & 0xFF) == 0x8B)) {
            return false;
        }
        byte[] raw = Files.readAllBytes(file.toPath());
        byte[] plain = gunzip(raw);
        if (isGzip(plain)) {
            plain = gunzip(plain);
        }
        Files.write(file.toPath(), plain);
        return true;
    }

    private static String readFirstKilobytes(File file, int limit) {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null && builder.length() < limit) {
                builder.append(line).append('\n');
            }
        } catch (IOException ex) {
            logger.log(Level.FINE, "Could not preview " + file.getName(), ex);
        }
        return builder.toString();
    }

    /**
     * True when the file holds a Stockholm alignment, decompressing it first if the payload
     * arrived compressed. Repairing the file here means an old cache written by an earlier
     * version heals itself instead of failing every later run.
     */
    private static boolean isStockholmText(File file) {
        if (file == null || !file.isFile() || file.length() == 0L) {
            return false;
        }
        try {
            if (gunzipInPlace(file)) {
                logger.info("Decompressed cached artefact: " + file.getName());
            }
            String preview = readFirstKilobytes(file, 4096);
            return preview.contains("STOCKHOLM") || preview.contains("#=GF");
        } catch (IOException ex) {
            logger.log(Level.WARNING, "Could not validate " + file.getName(), ex);
            return false;
        }
    }

    /** True when the file holds an HMMER profile, decompressing it first if needed. */
    private static boolean isHmmText(File file) {
        if (file == null || !file.isFile() || file.length() == 0L) {
            return false;
        }
        try {
            if (gunzipInPlace(file)) {
                logger.info("Decompressed cached artefact: " + file.getName());
            }
            String preview = readFirstKilobytes(file, 4096);
            return preview.contains("HMMER") || preview.contains("HMM ");
        } catch (IOException ex) {
            logger.log(Level.WARNING, "Could not validate " + file.getName(), ex);
            return false;
        }
    }

    private static boolean isGzip(byte[] data) {
        return data.length > 2 && (data[0] & 0xFF) == 0x1F && (data[1] & 0xFF) == 0x8B;
    }

    private static byte[] gunzip(byte[] data) throws IOException {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(data));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = gzip.read(buffer)) > 0) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private static boolean isTar(byte[] data) {
        if (data.length < 512) {
            return false;
        }
        String magic = new String(data, 257, 5, StandardCharsets.US_ASCII);
        return "ustar".equals(magic);
    }

    /** Minimal tar reader: walks the headers and returns the first regular file's bytes. */
    private static byte[] extractFirstFileFromTar(byte[] data) throws IOException {
        int offset = 0;
        while (offset + 512 <= data.length) {
            String name = readTarString(data, offset, 100);
            if (name.isEmpty()) {
                break;
            }
            long size = readTarOctal(data, offset + 124, 12);
            int type = data[offset + 156] & 0xFF;
            int dataStart = offset + 512;
            if ((type == 0 || type == '0') && size > 0 && dataStart + size <= data.length) {
                byte[] content = new byte[(int) size];
                System.arraycopy(data, dataStart, content, 0, (int) size);
                return content;
            }
            long padded = ((size + 511) / 512) * 512;
            offset = dataStart + (int) padded;
        }
        throw new IOException("The archive did not contain a usable file.");
    }

    private static String readTarString(byte[] data, int start, int length) {
        int end = start;
        int limit = Math.min(data.length, start + length);
        while (end < limit && data[end] != 0) {
            end++;
        }
        return new String(data, start, end - start, StandardCharsets.US_ASCII).trim();
    }

    private static long readTarOctal(byte[] data, int start, int length) {
        String text = new String(data, start, Math.min(length, data.length - start),
            StandardCharsets.US_ASCII).trim();
        if (text.isEmpty()) {
            return 0L;
        }
        try {
            return Long.parseLong(text, 8);
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    // ------------------------------------------------- Stockholm parsing

    /** Reads {@code #=GF} fields into {@link PfamFamilyInfo}. */
    public static PfamFamilyInfo parseStockholm(File stockholmFile) throws IOException {
        PfamFamilyInfo info = new PfamFamilyInfo();
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(stockholmFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("#=GF")) {
                    continue;
                }
                String rest = line.substring(4).trim();
                int space = rest.indexOf(' ');
                if (space <= 0) {
                    continue;
                }
                String key = rest.substring(0, space).trim();
                String value = rest.substring(space + 1).trim();
                switch (key) {
                    case "ID":
                        info.entryId = value;
                        break;
                    case "AC":
                        info.accession = stripSemicolon(value);
                        break;
                    case "DE":
                        info.description = stripSemicolon(value);
                        break;
                    case "GA":
                        info.gatherCutoff = stripSemicolon(value);
                        break;
                    case "TC":
                        info.trustedCutoff = stripSemicolon(value);
                        break;
                    case "NC":
                        info.noiseCutoff = stripSemicolon(value);
                        break;
                    case "SQ":
                        info.seedSequenceCount = parseLeadingInt(value);
                        break;
                    default:
                        break;
                }
            }
        }
        return info;
    }

    /**
     * Writes the ungapped seed sequences as FASTA. Alignment rows use {@code .} for insert
     * columns and {@code -} for gaps; both are removed to recover the original peptide.
     */
    public static int writeSeedPeptides(File stockholmFile, File target) throws IOException {
        Map<String, String> sequences = new LinkedHashMap<>();
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(stockholmFile), StandardCharsets.UTF_8))) {
            String line;
            boolean inAlignment = false;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("//")) {
                    break;
                }
                if (!inAlignment) {
                    // Only the rows after "#=GF SQ" are sequences.
                    if (line.startsWith("#=GF SQ")) {
                        inAlignment = true;
                    }
                    continue;
                }
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                int separator = indexOfWhitespace(trimmed);
                if (separator <= 0) {
                    continue;
                }
                String name = trimmed.substring(0, separator).trim();
                String aligned = trimmed.substring(separator).trim();
                StringBuilder cleaned = new StringBuilder(aligned.length());
                for (int i = 0; i < aligned.length(); i++) {
                    char c = aligned.charAt(i);
                    if (c == '.' || c == '-' || Character.isWhitespace(c)) {
                        continue;
                    }
                    cleaned.append(c);
                }
                if (cleaned.length() == 0) {
                    continue;
                }
                String id = name;
                int slash = id.indexOf('/');
                if (slash > 0) {
                    id = id.substring(0, slash);
                }
                if (sequences.containsKey(id)) {
                    sequences.put(id, sequences.get(id) + cleaned);
                } else {
                    sequences.put(id, cleaned.toString());
                }
            }
        }

        if (sequences.isEmpty()) {
            return 0;
        }
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(target))) {
            for (Map.Entry<String, String> entry : sequences.entrySet()) {
                writer.write(">" + entry.getKey());
                writer.newLine();
                String sequence = entry.getValue();
                for (int i = 0; i < sequence.length(); i += 60) {
                    writer.write(sequence.substring(i, Math.min(i + 60, sequence.length())));
                    writer.newLine();
                }
            }
        }
        return sequences.size();
    }

    private static int indexOfWhitespace(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private static String stripSemicolon(String value) {
        String trimmed = value == null ? "" : value.trim();
        while (trimmed.endsWith(";")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    private static int parseLeadingInt(String value) {
        String trimmed = value == null ? "" : value.trim();
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            } else if (digits.length() > 0) {
                break;
            }
        }
        if (digits.length() == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    // ---------------------------------------------------------- cache info

    private static void writeInfoFile(File target, PfamFamilyInfo info, List<String> messages)
            throws IOException {
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(target))) {
            writer.write("accession=" + info.accession);
            writer.newLine();
            writer.write("entry=" + info.entryId);
            writer.newLine();
            writer.write("description=" + info.description);
            writer.newLine();
            writer.write("ga=" + info.gatherCutoff);
            writer.newLine();
            writer.write("tc=" + info.trustedCutoff);
            writer.newLine();
            writer.write("nc=" + info.noiseCutoff);
            writer.newLine();
            writer.write("seeds=" + info.seedSequenceCount);
            writer.newLine();
            writer.write("downloaded=" + LocalDateTime.now().format(STAMP));
            writer.newLine();
            for (String message : messages) {
                writer.write("note=" + message.replace('\n', ' '));
                writer.newLine();
            }
        }
    }

    private static PfamFamilyInfo readInfoFile(File target, String fallbackAccession) {
        PfamFamilyInfo info = new PfamFamilyInfo();
        info.accession = fallbackAccession;
        if (target == null || !target.isFile()) {
            return info;
        }
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int equals = line.indexOf('=');
                if (equals <= 0) {
                    continue;
                }
                String key = line.substring(0, equals).trim();
                String value = line.substring(equals + 1).trim();
                switch (key) {
                    case "accession":
                        info.accession = value.isEmpty() ? fallbackAccession : value;
                        break;
                    case "entry":
                        info.entryId = value;
                        break;
                    case "description":
                        info.description = value;
                        break;
                    case "ga":
                        info.gatherCutoff = value;
                        break;
                    case "tc":
                        info.trustedCutoff = value;
                        break;
                    case "nc":
                        info.noiseCutoff = value;
                        break;
                    case "seeds":
                        info.seedSequenceCount = parseLeadingInt(value);
                        break;
                    default:
                        break;
                }
            }
        } catch (IOException ex) {
            logger.log(Level.FINE, "Could not read cached Pfam info", ex);
        }
        return info;
    }

    /** Copies a user-supplied HMM/seed file into the project so the run stays reproducible. */
    public static File copyIntoSources(File source, File targetDirectory, String targetName)
            throws IOException {
        if (source == null || !source.isFile()) {
            throw new IOException("Source file does not exist: "
                + (source == null ? "(null)" : source.getAbsolutePath()));
        }
        if (!targetDirectory.isDirectory() && !targetDirectory.mkdirs()) {
            throw new IOException("Could not create directory: " + targetDirectory.getAbsolutePath());
        }
        File target = new File(targetDirectory, targetName);
        Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return target;
    }
}
