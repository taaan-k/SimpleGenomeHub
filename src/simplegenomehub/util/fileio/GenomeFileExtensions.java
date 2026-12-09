/*
 * Genome File Extension Rules
 */
package simplegenomehub.util.fileio;

import java.util.Locale;

/**
 * Single source of truth for the file extensions the hub accepts.
 *
 * <p>Genome FASTA spellings drift between sources: {@code .fa}/{@code .fasta}/
 * {@code .fas} from TAIR, Ensembl and most plant databases, {@code .fna} from
 * NCBI datasets, {@code .fsa} from IMG/JGI and {@code .ffn} for nucleotide
 * feature files. Only the first three used to be recognised, so importing an
 * NCBI {@code .fna} genome succeeded and then every extraction button reported
 * a missing genome file. Keeping the list in one place stops that drift from
 * reappearing in the sixteen directory scans that share this rule.</p>
 */
public final class GenomeFileExtensions {

    /** Genome FASTA spellings, without the optional {@code .gz} suffix. */
    private static final String[] GENOME_FASTA = {
        ".fa", ".fasta", ".fas", ".fna", ".fsa", ".ffn"
    };

    /** Annotation spellings, without the optional {@code .gz} suffix. */
    private static final String[] ANNOTATION = {
        ".gff", ".gff3", ".gtf"
    };

    private static final String GZIP_SUFFIX = ".gz";

    private GenomeFileExtensions() {
    }

    /** True when the name looks like a genome FASTA file (compressed input allowed). */
    public static boolean isGenomeFasta(String fileName) {
        String lower = stripCompression(fileName);
        return lower != null && endsWithAny(lower, GENOME_FASTA);
    }

    /** True when the name looks like a GFF/GTF annotation file (compressed input allowed). */
    public static boolean isAnnotation(String fileName) {
        String lower = stripCompression(fileName);
        return lower != null && endsWithAny(lower, ANNOTATION);
    }

    /** True when the name ends in {@code .gz}. */
    public static boolean isGzipped(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(GZIP_SUFFIX);
    }

    /**
     * True for files the hub derives from the genome. Those are written next to
     * the genome and must never be mistaken for the genome itself.
     */
    public static boolean isDerivedSequenceFile(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.contains(".tbtools.")
            || lower.contains(".transcripts.")
            || lower.contains(".cds.")
            || lower.contains(".proteins.")
            || lower.contains(".all_");
    }

    /** The lower-case extension without a trailing {@code .gz}, or "" when absent. */
    public static String extensionOf(String fileName) {
        String lower = stripCompression(fileName);
        if (lower == null) {
            return "";
        }
        int dot = lower.lastIndexOf('.');
        return dot < 0 || dot == lower.length() - 1 ? "" : lower.substring(dot + 1);
    }

    private static String stripCompression(String fileName) {
        if (fileName == null) {
            return null;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(GZIP_SUFFIX)) {
            lower = lower.substring(0, lower.length() - GZIP_SUFFIX.length());
        }
        return lower;
    }

    private static boolean endsWithAny(String lower, String[] suffixes) {
        for (String suffix : suffixes) {
            if (lower.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }
}