/*
 * FASTA Index Builder for Fast Sequence Retrieval
 */
package simplegenomehub.util.fileio;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Creates and manages FASTA index files for efficient sequence retrieval
 * Based on samtools faidx format and TBtools FastaChunkReader patterns
 * 
 * @author SimpleGenomeHub
 */
public class FastaIndexBuilder {
    
    private static final Logger logger = Logger.getLogger(FastaIndexBuilder.class.getName());
    
    /**
     * FASTA index entry
     */
    public static class IndexEntry {
        private String seqId;
        private long length;
        private long offset;
        private int lineLength;
        private int lineLengthWithNewline;
        
        public IndexEntry(String seqId, long length, long offset, int lineLength, int lineLengthWithNewline) {
            this.seqId = seqId;
            this.length = length;
            this.offset = offset;
            this.lineLength = lineLength;
            this.lineLengthWithNewline = lineLengthWithNewline;
        }
        
        // Getters
        public String getSeqId() { return seqId; }
        public long getLength() { return length; }
        public long getOffset() { return offset; }
        public int getLineLength() { return lineLength; }
        public int getLineLengthWithNewline() { return lineLengthWithNewline; }
        
        @Override
        public String toString() {
            return String.format("%s\t%d\t%d\t%d\t%d", seqId, length, offset, lineLength, lineLengthWithNewline);
        }
    }
    
    /**
     * Build FASTA index for a file
     */
    public static boolean buildIndex(File fastaFile) {
        File indexFile = new File(fastaFile.getAbsolutePath() + ".fai");
        return buildIndex(fastaFile, indexFile);
    }
    
    /**
     * Build FASTA index with custom index file location
     */
    public static boolean buildIndex(File fastaFile, File indexFile) {
        logger.info("Building FASTA index for: " + fastaFile.getName());

        try {
            List<IndexEntry> entries = new ArrayList<>();

            // Read bytes rather than characters. BufferedReader hides the line terminator,
            // so the old "+1 for newline" calculation produced wrong offsets for CRLF files:
            // every line after the first one drifted by one byte and sequence lookups returned
            // shifted bases. The byte reader records the real terminator length (1 for LF/CR,
            // 2 for CRLF) so offsets are correct for all three conventions.
            try (InputStream input = new BufferedInputStream(new FileInputStream(fastaFile))) {
                ByteLineReader reader = new ByteLineReader(input);
                String currentSeqId = null;
                long currentLength = 0;
                long currentOffset = 0;
                long filePosition = 0;
                int lineLength = 0;
                int lineLengthWithNewline = 0;
                boolean firstSequenceLine = true;

                while (reader.nextLine()) {
                    int length = reader.getLineLength();
                    int lineBytes = length + reader.getTerminatorLength();
                    byte[] line = reader.getLine();

                    if (length > 0 && line[0] == '>') {
                        // Save previous sequence index entry
                        if (currentSeqId != null) {
                            entries.add(new IndexEntry(currentSeqId, currentLength, currentOffset,
                                                     lineLength, lineLengthWithNewline));
                        }

                        // Start new sequence
                        String header = new String(line, 1, length - 1, StandardCharsets.UTF_8);
                        currentSeqId = header.split("\\s+")[0];
                        currentLength = 0;
                        currentOffset = filePosition + lineBytes;
                        firstSequenceLine = true;

                    } else if (currentSeqId != null) {
                        // Sequence line
                        if (firstSequenceLine) {
                            lineLength = length;
                            lineLengthWithNewline = lineBytes;
                            firstSequenceLine = false;
                        }
                        currentLength += length;
                    }

                    filePosition += lineBytes;
                }

                // Save last sequence
                if (currentSeqId != null) {
                    entries.add(new IndexEntry(currentSeqId, currentLength, currentOffset,
                                             lineLength, lineLengthWithNewline));
                }
            }

            // Write index file
            try (PrintWriter writer = new PrintWriter(new FileWriter(indexFile))) {
                for (IndexEntry entry : entries) {
                    writer.println(entry.toString());
                }
            }

            logger.info("FASTA index created: " + entries.size() + " sequences indexed");
            return true;

        } catch (IOException e) {
            logger.log(Level.SEVERE, "Error building FASTA index", e);
            return false;
        }
    }

    /**
     * Reads one byte-oriented line and keeps the actual terminator length.
     * <p>
     * Java's {@link BufferedReader#readLine()} strips CR/LF and does not report whether the
     * file used LF, CR or CRLF, which is exactly the information a FASTA index needs for
     * byte offsets. This reader keeps that information and is also faster for very large
     * files because it works on a reusable line buffer.
     */
    private static final class ByteLineReader {
        private final InputStream input;
        private final byte[] readBuffer = new byte[1 << 16];
        private int readPosition = 0;
        private int readLimit = 0;
        private int pushedBack = -1;

        private byte[] line = new byte[256];
        private int lineLength = 0;
        private int terminatorLength = 0;

        ByteLineReader(InputStream input) {
            this.input = input;
        }

        boolean nextLine() throws IOException {
            int first = readByte();
            if (first < 0) {
                return false;
            }

            lineLength = 0;
            terminatorLength = 0;

            int value = first;
            while (value >= 0 && value != '\n' && value != '\r') {
                append((byte) value);
                value = readByte();
            }

            if (value == '\r') {
                terminatorLength = 1;
                int next = readByte();
                if (next == '\n') {
                    terminatorLength = 2;
                } else if (next >= 0) {
                    pushedBack = next;
                }
            } else if (value == '\n') {
                terminatorLength = 1;
            }
            return true;
        }

        byte[] getLine() {
            return line;
        }

        int getLineLength() {
            return lineLength;
        }

        int getTerminatorLength() {
            return terminatorLength;
        }

        private int readByte() throws IOException {
            if (pushedBack >= 0) {
                int value = pushedBack;
                pushedBack = -1;
                return value;
            }

            if (readPosition >= readLimit) {
                readLimit = input.read(readBuffer);
                readPosition = 0;
                if (readLimit <= 0) {
                    return -1;
                }
            }
            return readBuffer[readPosition++] & 0xFF;
        }

        private void append(byte value) {
            if (lineLength == line.length) {
                byte[] grown = new byte[line.length * 2];
                System.arraycopy(line, 0, grown, 0, lineLength);
                line = grown;
            }
            line[lineLength++] = value;
        }
    }
    
    /**
     * Load FASTA index from file
     */
    public static Map<String, IndexEntry> loadIndex(File indexFile) {
        Map<String, IndexEntry> index = new HashMap<>();
        
        if (!indexFile.exists()) {
            logger.warning("Index file not found: " + indexFile.getAbsolutePath());
            return index;
        }
        
        try (BufferedReader reader = new BufferedReader(new FileReader(indexFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                
                String[] parts = line.split("\t");
                if (parts.length >= 5) {
                    try {
                        String seqId = parts[0];
                        long length = Long.parseLong(parts[1]);
                        long offset = Long.parseLong(parts[2]);
                        int lineLength = Integer.parseInt(parts[3]);
                        int lineLengthWithNewline = Integer.parseInt(parts[4]);
                        
                        IndexEntry entry = new IndexEntry(seqId, length, offset, lineLength, lineLengthWithNewline);
                        index.put(seqId, entry);
                        
                    } catch (NumberFormatException e) {
                        logger.warning("Invalid index entry: " + line);
                    }
                }
            }
        } catch (IOException e) {
            logger.log(Level.WARNING, "Error loading FASTA index", e);
        }
        
        logger.info("Loaded FASTA index: " + index.size() + " sequences");
        return index;
    }
    
    /**
     * Extract sequence using index (efficient for large files)
     */
    public static String extractSequence(File fastaFile, Map<String, IndexEntry> index, String seqId) {
        return extractSequence(fastaFile, index, seqId, 1, -1);
    }
    
    /**
     * Extract subsequence using index
     */
    public static String extractSequence(File fastaFile, Map<String, IndexEntry> index, 
                                       String seqId, int start, int end) {
        IndexEntry entry = index.get(seqId);
        if (entry == null) {
            logger.warning("Sequence not found in index: " + seqId);
            return null;
        }
        
        // Validate coordinates
        if (start < 1) start = 1;
        if (end < 0 || end > entry.getLength()) end = (int) entry.getLength();
        if (start > end) {
            logger.warning("Invalid coordinates: start=" + start + ", end=" + end);
            return null;
        }
        
        try (RandomAccessFile raf = new RandomAccessFile(fastaFile, "r")) {
            StringBuilder sequence = new StringBuilder();
            
            // Calculate file positions for the requested region
            long startPos = calculateFilePosition(entry, start);
            long endPos = calculateFilePosition(entry, end + 1);
            
            raf.seek(startPos);
            
            byte[] buffer = new byte[(int) (endPos - startPos)];
            int bytesRead = raf.read(buffer);
            
            // Parse the read data and extract sequence
            String data = new String(buffer, 0, bytesRead, StandardCharsets.UTF_8);
            for (String line : data.split("\n")) {
                if (!line.startsWith(">")) {
                    sequence.append(line.trim());
                }
            }
            
            // The read already starts at "start", so do not subtract "start" again.
            // Only trim bytes that belong to line terminators at the end of the range.
            String fullSequence = sequence.toString();
            int requestedLength = end - start + 1;
            if (fullSequence.length() > requestedLength) {
                return fullSequence.substring(0, requestedLength);
            }
            return fullSequence;
            
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Error extracting sequence: " + seqId, e);
            return null;
        }
    }
    
    /**
     * Calculate file position for a given sequence coordinate
     */
    private static long calculateFilePosition(IndexEntry entry, int seqPos) {
        if (seqPos <= 1 || entry.getLineLength() <= 0) {
            return entry.getOffset();
        }
        
        int adjustedPos = seqPos - 1; // Convert to 0-based
        int fullLines = adjustedPos / entry.getLineLength();
        int remainingBases = adjustedPos % entry.getLineLength();
        
        return entry.getOffset() + (fullLines * entry.getLineLengthWithNewline()) + remainingBases;
    }
    
    /**
     * Get sequence information from index
     */
    public static Map<String, Object> getSequenceInfo(Map<String, IndexEntry> index) {
        Map<String, Object> info = new HashMap<>();
        
        int sequenceCount = index.size();
        long totalLength = index.values().stream().mapToLong(IndexEntry::getLength).sum();
        
        // Find longest and shortest sequences
        OptionalLong maxLength = index.values().stream().mapToLong(IndexEntry::getLength).max();
        OptionalLong minLength = index.values().stream().mapToLong(IndexEntry::getLength).min();
        
        info.put("sequenceCount", sequenceCount);
        info.put("totalLength", totalLength);
        info.put("maxSequenceLength", maxLength.orElse(0));
        info.put("minSequenceLength", minLength.orElse(0));
        info.put("averageLength", sequenceCount > 0 ? totalLength / sequenceCount : 0);
        
        // Get sequence IDs
        List<String> seqIds = new ArrayList<>(index.keySet());
        seqIds.sort(String::compareTo);
        info.put("sequenceIds", seqIds);
        
        return info;
    }
    
    /**
     * Validate existing index against FASTA file
     */
    public static boolean validateIndex(File fastaFile, File indexFile) {
        if (!indexFile.exists()) {
            return false;
        }
        
        // Check if index is newer than FASTA file
        if (indexFile.lastModified() < fastaFile.lastModified()) {
            logger.info("Index file is older than FASTA file, needs rebuilding");
            return false;
        }
        
        Map<String, IndexEntry> index = loadIndex(indexFile);
        if (index.isEmpty()) {
            return false;
        }
        
        // Quick validation: check if we can read first sequence
        try {
            String firstSeqId = index.keySet().iterator().next();
            String sequence = extractSequence(fastaFile, index, firstSeqId, 1, 100);
            return sequence != null && !sequence.isEmpty();
            
        } catch (Exception e) {
            logger.warning("Index validation failed: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Ensure index exists and is valid, create if necessary
     */
    public static boolean ensureIndex(File fastaFile) {
        File indexFile = new File(fastaFile.getAbsolutePath() + ".fai");
        
        if (validateIndex(fastaFile, indexFile)) {
            logger.info("Valid FASTA index found for: " + fastaFile.getName());
            return true;
        }
        
        logger.info("Creating FASTA index for: " + fastaFile.getName());
        return buildIndex(fastaFile, indexFile);
    }
}