package simplegenomehub.genefamily;

import simplegenomehub.util.fileio.BundledToolRunner;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Records everything needed to reproduce and cite one identification run.
 *
 * <p>A run is only useful if the thresholds, tool versions and input fingerprints travel with
 * it, so every step writes into this object and the result is a single
 * {@code run-metadata.txt}. That file is what a methods section can be written from later.</p>
 */
public final class FamilyRunMetadata {

    private static final Logger logger = Logger.getLogger(FamilyRunMetadata.class.getName());
    private static final DateTimeFormatter TIMESTAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int HASH_BUFFER = 1 << 20;

    private final List<String> header = new ArrayList<>();
    private final List<String> tools = new ArrayList<>();
    private final List<String> parameters = new ArrayList<>();
    private final List<String> inputs = new ArrayList<>();
    private final List<String> timings = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();

    public FamilyRunMetadata() {
        header.add("Generated: " + LocalDateTime.now().format(TIMESTAMP));
    }

    public void addHeader(String key, String value) {
        header.add(key + ": " + safe(value));
    }

    /**
     * Records a tool: resolved path, best-effort version banner, size and fingerprint.
     * A version probe that fails is not fatal — the path and hash still identify the binary.
     */
    public void addTool(String label, File executable, String arguments) {
        if (executable == null) {
            tools.add(label + ": (not found)");
            return;
        }
        StringBuilder builder = new StringBuilder();
        builder.append(label).append(": ").append(safe(executable.getAbsolutePath()));
        String version = detectVersion(executable);
        if (!version.isEmpty()) {
            builder.append("  [").append(version).append(']');
        }
        builder.append("\n    size: ").append(executable.length()).append(" bytes");
        String hash = shortHash(executable);
        if (!hash.isEmpty()) {
            builder.append(", md5(first 8): ").append(hash);
        }
        if (arguments != null && !arguments.trim().isEmpty()) {
            builder.append("\n    arguments: ").append(arguments.trim());
        }
        tools.add(builder.toString());
    }

    public void addParameter(String key, String value) {
        parameters.add(key + " = " + safe(value));
    }

    /** Records an input file with its size and md5 so the same data can be verified later. */
    public void addInput(String role, File file) {
        if (file == null) {
            return;
        }
        StringBuilder builder = new StringBuilder();
        builder.append(role).append(": ").append(safe(file.getAbsolutePath()));
        if (file.isFile()) {
            builder.append("\n    size: ").append(file.length()).append(" bytes");
            String hash = md5(file);
            if (!hash.isEmpty()) {
                builder.append(", md5: ").append(hash);
            }
        } else {
            builder.append("\n    (file missing)");
        }
        inputs.add(builder.toString());
    }

    public void addTiming(String step, long elapsedMillis) {
        timings.add(String.format("%-28s %8.2f s", step, elapsedMillis / 1000.0));
    }

    public void addNote(String note) {
        if (note != null && !note.trim().isEmpty()) {
            notes.add(note.trim());
        }
    }

    /** Serialises every section; missing sections are simply omitted. */
    public void write(File target) throws IOException {
        if (target == null) {
            throw new IOException("No metadata target was specified.");
        }
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(target))) {
            appendSection(writer, "RUN", header);
            appendSection(writer, "TOOLS", tools);
            appendSection(writer, "PARAMETERS", parameters);
            appendSection(writer, "INPUTS", inputs);
            appendSection(writer, "TIMINGS", timings);
            appendSection(writer, "NOTES", notes);
        }
    }

    private static void appendSection(BufferedWriter writer, String title, List<String> lines)
            throws IOException {
        if (lines == null || lines.isEmpty()) {
            return;
        }
        writer.write("## " + title);
        writer.newLine();
        for (String line : lines) {
            for (String part : line.split("\n", -1)) {
                writer.write(part);
                writer.newLine();
            }
        }
        writer.newLine();
    }

    /** First line of {@code -version}; empty when the tool does not answer. */
    private static String detectVersion(File executable) {
        try {
            BundledToolRunner.Result result = BundledToolRunner.run(
                Collections.singletonList(executable.getAbsolutePath()),
                executable.getParentFile(),
                executable.getParentFile(),
                15_000L,
                null
            );
            for (String line : result.getOutput().split("\\r?\\n")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    return trimmed.length() > 120 ? trimmed.substring(0, 120) : trimmed;
                }
            }
        } catch (Exception ex) {
            logger.log(Level.FINE, "Version probe failed for " + executable.getName(), ex);
        }
        return "";
    }

    private static String md5(File file) {
        try (InputStream input = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] buffer = new byte[HASH_BUFFER];
            int read;
            while ((read = input.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            return toHex(digest.digest());
        } catch (Exception ex) {
            logger.log(Level.FINE, "md5 failed for " + file.getName(), ex);
            return "";
        }
    }

    private static String shortHash(File file) {
        String full = md5(file);
        return full.length() >= 8 ? full.substring(0, 8) : full;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            builder.append(Character.forDigit((value >> 4) & 0xF, 16));
            builder.append(Character.forDigit(value & 0xF, 16));
        }
        return builder.toString();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
