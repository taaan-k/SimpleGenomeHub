package simplegenomehub.genefamily.pfam;

import simplegenomehub.config.SimpleGenomeHubConfig;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;

/**
 * The downloaded Pfam profile library, shared by every genome.
 *
 * <p>This follows the convention the annotation libraries already use: one global copy under the
 * application home, its location recorded in the configuration, and a resolve step that looks
 * for that copy before anything else. The GO OBO file lives directly in
 * {@code ~/.SimpleGenomeHub/} and the KEGG back ends in {@code ~/.SimpleGenomeHub/kegg_backend/};
 * the Pfam library — far larger, with a temporary archive beside it — gets its own folder:</p>
 *
 * <pre>
 * ~/.SimpleGenomeHub/pfam_library/
 *     Pfam-A.hmm              the pressed-free profile library used by hmmsearch
 *     Pfam-A.hmm.meta.txt     source URL, download time, size
 * </pre>
 *
 * <p>{@link #resolve()} returns whatever is already there; {@link #download} is only called when
 * nothing usable was found.</p>
 */
public final class PfamLibraryManager {

    private static final Logger logger = Logger.getLogger(PfamLibraryManager.class.getName());

    /** Folder under the application home, alongside {@code kegg_backend}. */
    public static final String CACHE_SUBDIR = "pfam_library";
    public static final String LIBRARY_FILE_NAME = "Pfam-A.hmm";
    public static final String META_FILE_NAME = LIBRARY_FILE_NAME + ".meta.txt";

    /**
     * EBI's Pfam release directory. InterPro now curates Pfam but the profile library is still
     * published here; the file is a single gzip of every family model.
     */
    public static final String DOWNLOAD_URL =
        "https://ftp.ebi.ac.uk/pub/databases/Pfam/current_release/Pfam-A.hmm.gz";

    /** A truncated or wrong download is caught by this: the real library is far larger. */
    private static final long MINIMUM_PLAUSIBLE_SIZE = 50L * 1024L * 1024L;
    /**
     * Parallel ranges. The server throttles each connection: measured from this network, one
     * stream gave 3 KB/s, four 103 KB/s, eight 157 KB/s and sixteen 390 KB/s. Sixteen brings the
     * 628 MB archive down to roughly half an hour instead of two days.
     */
    private static final int MAX_CONNECTIONS = 16;
    private static final long MIN_RANGE_BYTES = 4L * 1024L * 1024L;
    private static final int CONNECT_TIMEOUT_MS = 30_000;
    private static final int READ_TIMEOUT_MS = 180_000;
    private static final String USER_AGENT = "SimpleGenomeHub (gene family module)";
    private static final DateTimeFormatter STAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public enum SourceType {
        CONFIGURED_PATH,
        GLOBAL_CACHE,
        DIALOG_OVERRIDE,
        MISSING
    }

    /** Where a usable library was found, or a message saying why there is none. */
    public static final class Resolution {
        private final File file;
        private final SourceType sourceType;
        private final String message;

        private Resolution(File file, SourceType sourceType, String message) {
            this.file = file;
            this.sourceType = sourceType;
            this.message = message;
        }

        public File getFile() {
            return file;
        }

        public SourceType getSourceType() {
            return sourceType;
        }

        public boolean exists() {
            return file != null && file.isFile();
        }

        public String getMessage() {
            return message;
        }
    }

    /** Download progress: text plus byte counts (total may be -1 when unknown). */
    public interface Progress {
        void message(String text);

        void bytes(long downloaded, long total);
    }

    private PfamLibraryManager() {
    }

    // ------------------------------------------------------------------ paths

    public static File getDefaultDirectory() {
        return new File(SimpleGenomeHubConfig.getInstance().getHomeDir(), CACHE_SUBDIR);
    }

    public static File getDefaultLibraryFile() {
        return new File(getDefaultDirectory(), LIBRARY_FILE_NAME);
    }

    public static File getMetaFile() {
        return new File(getDefaultDirectory(), META_FILE_NAME);
    }

    // ---------------------------------------------------------------- resolve

    /** Looks for a usable library: the configured path first, then the global cache. */
    public static Resolution resolve() {
        SimpleGenomeHubConfig config = SimpleGenomeHubConfig.getInstance();
        String configured = config.getProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_PATH);
        if (configured != null && !configured.trim().isEmpty()) {
            File file = new File(configured.trim());
            if (isUsableLibrary(file)) {
                return new Resolution(file, SourceType.CONFIGURED_PATH,
                    "Using the Pfam library at " + file.getAbsolutePath() + ".");
            }
            if (file.isFile()) {
                logger.warning("The configured Pfam library is not usable: " + file.getAbsolutePath());
            }
        }
        File cached = getDefaultLibraryFile();
        if (isUsableLibrary(cached)) {
            return new Resolution(cached, SourceType.GLOBAL_CACHE,
                "Using the downloaded Pfam library at " + cached.getAbsolutePath() + ".");
        }
        return new Resolution(null, SourceType.MISSING,
            "No Pfam library yet. It is downloaded once (" + describeDownloadSize()
                + ") and then reused for every family.");
    }

    /** Like {@link #resolve()} but lets the user point at a library kept elsewhere. */
    public static Resolution resolve(File override) {
        if (override != null && isUsableLibrary(override)) {
            return new Resolution(override, SourceType.DIALOG_OVERRIDE,
                "Using " + override.getAbsolutePath() + ".");
        }
        if (override != null && override.isFile()) {
            return new Resolution(null, SourceType.MISSING,
                "That file does not look like a Pfam profile library: " + override.getAbsolutePath());
        }
        return resolve();
    }

    /** Records a library the user picked, so the next run finds it without asking. */
    public static void remember(File libraryFile) {
        if (libraryFile == null || !libraryFile.isFile()) {
            return;
        }
        SimpleGenomeHubConfig config = SimpleGenomeHubConfig.getInstance();
        config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_PATH, libraryFile.getAbsolutePath());
        config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_LAST_SOURCE, "user_selected");
        config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_LAST_VERIFIED_EPOCH,
            String.valueOf(System.currentTimeMillis()));
    }

    public static void forget() {
        SimpleGenomeHubConfig config = SimpleGenomeHubConfig.getInstance();
        config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_PATH, null);
        config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_LAST_SOURCE, null);
        config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_LAST_VERIFIED_EPOCH, null);
    }

    /**
     * True when the file really is a multi-model HMMER library.
     *
     * <p>Only the head and tail are read, so the check stays fast on a 1.7 GB file.</p>
     */
    public static boolean isUsableLibrary(File file) {
        if (file == null || !file.isFile() || file.length() < MINIMUM_PLAUSIBLE_SIZE) {
            return false;
        }
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String first = reader.readLine();
            if (first == null || !first.startsWith("HMMER")) {
                return false;
            }
            String line;
            boolean hasName = false;
            boolean hasAccession = false;
            int lines = 0;
            while ((line = reader.readLine()) != null && lines++ < 200) {
                if (line.startsWith("NAME ")) {
                    hasName = true;
                } else if (line.startsWith("ACC ") && line.contains("PF")) {
                    hasAccession = true;
                }
                if (hasName && hasAccession) {
                    return true;
                }
            }
            return hasName && hasAccession;
        } catch (IOException ex) {
            logger.log(Level.FINE, "Could not validate " + file.getName(), ex);
            return false;
        }
    }

    /** Human readable size of the archive the user is about to fetch. */
    public static String describeDownloadSize() {
        return "about 600 MB";
    }

    // --------------------------------------------------------------- download

    /**
     * Downloads and unpacks the library into the global folder.
     *
     * <p>The archive is streamed to a temporary file, decompressed next to it, validated, and only
     * then moved into place, so an interrupted download never leaves a half-usable library behind.
     * </p>
     */
    /**
     * Downloads and unpacks the library into the global folder.
     *
     * <p>EBI throttles each connection: a single stream measured about 3 KB/s from China, while
     * eight ranged connections reached around 160 KB/s. The archive is therefore fetched as
     * several byte ranges in parallel, each range written to its own part file, so an interrupted
     * download resumes instead of starting over. Nothing is moved into place until the whole
     * archive has been fetched, unpacked and validated.</p>
     */
    public static File download(Progress progress, BooleanSupplier cancelled) throws IOException {
        File directory = getDefaultDirectory();
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create the Pfam folder: " + directory.getAbsolutePath());
        }
        if (directory.getAbsolutePath().matches(".*\\s.*")) {
            logger.warning("The Pfam folder contains a space; hmmsearch may reject its paths: "
                + directory.getAbsolutePath());
        }

        File archive = new File(directory, LIBRARY_FILE_NAME + ".gz");
        File unpacked = new File(directory, LIBRARY_FILE_NAME + ".part");
        File target = getDefaultLibraryFile();
        boolean completed = false;
        try {
            long total = probeArchiveSize();
            if (total > 0L) {
                fetchRanges(directory, archive, total, progress, cancelled);
            } else {
                logger.info("Range requests are unsupported; falling back to one stream.");
                fetchSingleStream(archive, progress, cancelled);
            }
            unpack(archive, unpacked, progress, cancelled);
            if (!isUsableLibrary(unpacked)) {
                throw new IOException("The downloaded file is not a usable Pfam library "
                    + "(truncated or unexpected format).");
            }
            Files.move(unpacked.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            writeMeta(target, archive.length());
            SimpleGenomeHubConfig config = SimpleGenomeHubConfig.getInstance();
            config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_PATH, target.getAbsolutePath());
            config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_LAST_SOURCE, DOWNLOAD_URL);
            config.setProperty(SimpleGenomeHubConfig.PFAM_LIBRARY_LAST_VERIFIED_EPOCH,
                String.valueOf(System.currentTimeMillis()));
            completed = true;
            return target;
        } finally {
            // The archive is redundant once it has been unpacked (0.6 GB against 1.7 GB).
            deleteQuietly(archive);
            if (unpacked.exists()) {
                deleteQuietly(unpacked);
            }
            if (completed) {
                clearChunkFiles(directory);
            }
            // On failure or cancellation the part files stay behind, so the next attempt resumes
            // instead of downloading half a gigabyte again.
        }
    }

    /** Total size of the archive, or -1 when the server will not report or range it. */
    private static long probeArchiveSize() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(DOWNLOAD_URL).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Range", "bytes=0-0");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_PARTIAL) {
                logger.info("Range probe answered HTTP " + status
                    + "; the whole file will be fetched in one stream.");
                return -1L;
            }
            String contentRange = connection.getHeaderField("Content-Range");
            if (contentRange != null) {
                int slash = contentRange.lastIndexOf('/');
                if (slash > 0) {
                    return Long.parseLong(contentRange.substring(slash + 1).trim());
                }
            }
        } catch (Exception ex) {
            logger.log(Level.FINE, "Range probe failed", ex);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
        return -1L;
    }

    /** Fetches the archive as parallel byte ranges, then joins them into one file. */
    private static void fetchRanges(File directory, File archive, long total, Progress progress,
                                    BooleanSupplier cancelled) throws IOException {
        int connections = (int) Math.max(1L, Math.min(MAX_CONNECTIONS, total / MIN_RANGE_BYTES));
        long rangeSize = (total + connections - 1L) / connections;
        List<RangeTask> tasks = new ArrayList<>(connections);
        for (int index = 0; index < connections; index++) {
            long start = index * rangeSize;
            long end = Math.min(total - 1L, start + rangeSize - 1L);
            if (start > end) {
                break;
            }
            tasks.add(new RangeTask(index, start, end,
                new File(directory, LIBRARY_FILE_NAME + ".gz.part" + index)));
        }
        if (progress != null) {
            progress.message("Downloading " + describeDownloadSize() + " from EBI using "
                + tasks.size() + " parallel connections"
                + (anyPartExists(tasks) ? " (resuming)" : "") + "...");
        }

        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        List<Thread> workers = new ArrayList<>(tasks.size());
        for (RangeTask task : tasks) {
            Thread worker = new Thread(() -> {
                try {
                    task.fetch(cancelled);
                } catch (Throwable error) {
                    failure.compareAndSet(null, error);
                    finished.set(true);
                }
            }, "pfam-download-" + task.index);
            worker.setDaemon(true);
            workers.add(worker);
        }

        Thread reporter = new Thread(() -> {
            while (!finished.get()) {
                long done = 0L;
                for (RangeTask task : tasks) {
                    done += task.currentBytes();
                }
                if (progress != null) {
                    progress.bytes(done, total);
                }
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }, "pfam-download-progress");
        reporter.setDaemon(true);
        reporter.start();

        for (Thread worker : workers) {
            worker.start();
        }
        for (Thread worker : workers) {
            try {
                worker.join();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IOException("Download interrupted.");
            }
        }
        finished.set(true);
        reporter.interrupt();

        if (cancelled != null && cancelled.getAsBoolean()) {
            throw new IOException("Download cancelled.");
        }
        Throwable error = failure.get();
        if (error != null) {
            throw new IOException("Download failed: " + error.getMessage(), error);
        }

        joinRanges(tasks, archive, total);
    }

    private static boolean anyPartExists(List<RangeTask> tasks) {
        for (RangeTask task : tasks) {
            if (task.file.isFile() && task.file.length() > 0L) {
                return true;
            }
        }
        return false;
    }

    private static void joinRanges(List<RangeTask> tasks, File archive, long total)
            throws IOException {
        try (OutputStream output = new BufferedOutputStream(new FileOutputStream(archive),
            256 * 1024)) {
            for (RangeTask task : tasks) {
                if (!task.file.isFile() || task.file.length() != task.length()) {
                    throw new IOException("Range " + task.index + " is incomplete: "
                        + (task.file.isFile() ? task.file.length() : 0L) + " of " + task.length()
                        + " bytes.");
                }
                try (InputStream input = new BufferedInputStream(new FileInputStream(task.file),
                    256 * 1024)) {
                    copyStream(input, output);
                }
            }
        }
        if (archive.length() != total) {
            throw new IOException("The joined archive is " + archive.length() + " bytes but "
                + total + " were expected.");
        }
    }

    private static void fetchSingleStream(File archive, Progress progress, BooleanSupplier cancelled)
            throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(DOWNLOAD_URL).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + status + " while downloading " + DOWNLOAD_URL);
            }
            long total = connection.getContentLengthLong();
            long done = 0L;
            long lastReport = 0L;
            try (InputStream input = new BufferedInputStream(connection.getInputStream(), 256 * 1024);
                 OutputStream output = new BufferedOutputStream(new FileOutputStream(archive),
                     256 * 1024)) {
                byte[] buffer = new byte[256 * 1024];
                int read;
                while ((read = input.read(buffer)) > 0) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        throw new IOException("Download cancelled.");
                    }
                    output.write(buffer, 0, read);
                    done += read;
                    if (progress != null && done - lastReport > 4L * 1024L * 1024L) {
                        lastReport = done;
                        progress.bytes(done, total);
                    }
                }
            }
            if (progress != null) {
                progress.bytes(done, total);
            }
            if (done == 0L) {
                throw new IOException("The download was empty: " + DOWNLOAD_URL);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** One byte range of the archive, written to its own part file so it can resume. */
    private static final class RangeTask {
        private final int index;
        private final long start;
        private final long end;
        private final File file;
        private volatile long written;

        RangeTask(int index, long start, long end, File file) {
            this.index = index;
            this.start = start;
            this.end = end;
            this.file = file;
        }

        long length() {
            return end - start + 1L;
        }

        long currentBytes() {
            long onDisk = file.isFile() ? file.length() : 0L;
            return Math.min(length(), Math.max(written, onDisk));
        }

        void fetch(BooleanSupplier cancelled) throws IOException {
            long already = file.isFile() ? file.length() : 0L;
            if (already == length()) {
                written = already;
                return;
            }
            long from = already > 0L && already < length() ? start + already : start;
            if (already >= length()) {
                // A stale, oversized part: start clean.
                already = 0L;
                from = start;
                deleteQuietly(file);
            }
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(DOWNLOAD_URL).openConnection();
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", USER_AGENT);
                connection.setRequestProperty("Range", "bytes=" + from + "-" + end);
                int status = connection.getResponseCode();
                if (status != HttpURLConnection.HTTP_PARTIAL) {
                    throw new IOException("range answered HTTP " + status
                        + " instead of 206 Partial Content");
                }
                long bytes = already;
                try (InputStream input = new BufferedInputStream(connection.getInputStream(),
                        256 * 1024);
                     OutputStream output = new BufferedOutputStream(new FileOutputStream(file,
                        already > 0L), 256 * 1024)) {
                    byte[] buffer = new byte[256 * 1024];
                    int read;
                    while ((read = input.read(buffer)) > 0) {
                        if (cancelled != null && cancelled.getAsBoolean()) {
                            throw new IOException("Download cancelled.");
                        }
                        output.write(buffer, 0, read);
                        bytes += read;
                        written = bytes;
                    }
                }
                written = bytes;
                if (bytes != length()) {
                    throw new IOException("range " + index + " stopped at " + bytes
                        + " of " + length() + " bytes");
                }
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
    }

    private static void clearChunkFiles(File directory) {
        File[] files = directory.listFiles((dir, name) ->
            name.startsWith(LIBRARY_FILE_NAME + ".gz.part"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            deleteQuietly(file);
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            file.deleteOnExit();
        }
    }

    private static void copyStream(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[256 * 1024];
        int read;
        while ((read = input.read(buffer)) > 0) {
            output.write(buffer, 0, read);
        }
    }

    private static void unpack(File archive, File target, Progress progress, BooleanSupplier cancelled)
            throws IOException {
        if (progress != null) {
            progress.message("Unpacking the library (about 1.7 GB when decompressed)...");
        }
        try (InputStream input = new GZIPInputStream(
                 new BufferedInputStream(new FileInputStream(archive)), 256 * 1024);
             OutputStream output = new BufferedOutputStream(new FileOutputStream(target), 256 * 1024)) {
            byte[] buffer = new byte[256 * 1024];
            int read;
            long done = 0L;
            long lastReport = 0L;
            while ((read = input.read(buffer)) > 0) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    throw new IOException("Unpacking cancelled.");
                }
                output.write(buffer, 0, read);
                done += read;
                if (progress != null && done - lastReport > 64L * 1024L * 1024L) {
                    lastReport = done;
                    progress.bytes(done, -1L);
                }
            }
        }
    }
    private static void writeMeta(File libraryFile, long archiveBytes) {
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(getMetaFile()))) {
            writer.write("source = " + DOWNLOAD_URL);
            writer.newLine();
            writer.write("downloaded = " + LocalDateTime.now().format(STAMP));
            writer.newLine();
            writer.write("archive bytes = " + archiveBytes);
            writer.newLine();
            writer.write("library bytes = " + libraryFile.length());
            writer.newLine();
        } catch (IOException ex) {
            logger.log(Level.FINE, "Could not write the Pfam library metadata", ex);
        }
    }

    /** Last download time from the metadata file, empty when unknown. */
    public static String readMetaSummary() {
        File meta = getMetaFile();
        if (!meta.isFile()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader(meta))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int equals = line.indexOf('=');
                if (equals <= 0) {
                    continue;
                }
                String key = line.substring(0, equals).trim();
                String value = line.substring(equals + 1).trim();
                if ("downloaded".equals(key)) {
                    builder.append("downloaded ").append(value);
                } else if ("library bytes".equals(key)) {
                    if (builder.length() > 0) {
                        builder.append(", ");
                    }
                    builder.append(Math.round(parseLong(value) / (1024.0 * 1024.0)))
                        .append(" MB");
                }
            }
        } catch (IOException ex) {
            logger.log(Level.FINE, "Could not read the Pfam library metadata", ex);
        }
        return builder.toString();
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }
}
