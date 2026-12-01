package simplegenomehub.i18n;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Development checker for the language files.
 *
 * <p>Checks that every language bundle has the same keys as {@code en.json},
 * that each key uses the same placeholders in every language, that no value is
 * empty, and (when {@code src/} is present) that no bundle key is unused by the
 * source code.</p>
 *
 * <p>Run it with {@code java -cp build/classes:lib/* simplegenomehub.i18n.I18nCheck}.
 * Pass {@code --strict} to exit with status 1 when a problem is found, which is
 * what CI should use.</p>
 */
public final class I18nCheck {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)}");

    private I18nCheck() {
    }

    public static void main(String[] args) throws Exception {
        boolean strict = false;
        for (String arg : args) {
            if ("--strict".equals(arg)) {
                strict = true;
            }
        }

        I18n.initialize();
        Map<String, String> english = I18n.texts(I18n.ENGLISH);
        if (english.isEmpty()) {
            System.out.println("ERROR: the English bundle could not be loaded.");
            System.exit(1);
        }

        List<String> problems = new ArrayList<>();
        System.out.println("English keys: " + english.size());

        for (String code : I18n.supportedLanguages()) {
            if (I18n.ENGLISH.equals(code)) {
                continue;
            }
            Map<String, String> other = I18n.texts(code);
            System.out.println(I18n.languageName(code) + " (" + code + ") keys: " + other.size());

            for (String key : english.keySet()) {
                if (!other.containsKey(key)) {
                    problems.add("[" + code + "] missing key: " + key);
                    continue;
                }
                String value = other.get(key);
                if (value == null || value.trim().isEmpty()) {
                    problems.add("[" + code + "] empty value: " + key);
                    continue;
                }
                if (!placeholders(english.get(key)).equals(placeholders(value))) {
                    problems.add("[" + code + "] placeholder mismatch: " + key
                        + " en=" + placeholders(english.get(key)) + " " + code + "=" + placeholders(value));
                }
            }
            for (String key : other.keySet()) {
                if (!english.containsKey(key)) {
                    problems.add("[" + code + "] key not present in English: " + key);
                }
            }
        }

        for (Map.Entry<String, String> entry : english.entrySet()) {
            String key = entry.getKey();
            if (entry.getValue() == null || entry.getValue().trim().isEmpty()) {
                problems.add("[en] empty value: " + key);
            }
            if (key.contains(" ") || key.isEmpty()) {
                problems.add("[en] invalid key spelling: '" + key + "'");
            }
        }

        Set<String> unused = unusedKeys(english.keySet());
        for (String key : unused) {
            problems.add("unused key (not referenced by source): " + key);
        }

        Set<String> missing = missingReferencedKeys(english.keySet());
        for (String key : missing) {
            problems.add("referenced key missing from en.json: " + key);
        }

        System.out.println("Placeholders are compared per key; keys are compared against en.json.");
        if (problems.isEmpty()) {
            System.out.println("PASS: language files are consistent.");
            return;
        }

        System.out.println("Problems: " + problems.size());
        for (String problem : problems) {
            System.out.println("  " + problem);
        }
        if (strict) {
            System.exit(1);
        }
    }

    private static Set<String> placeholders(String text) {
        Set<String> names = new TreeSet<>();
        if (text == null) {
            return names;
        }
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    /**
     * Keys that no source file mentions as a string literal. Only runs when the
     * source tree is available (development checkout).
     */
    private static Set<String> unusedKeys(Set<String> keys) throws IOException {
        Set<String> unused = new LinkedHashSet<>();
        Path sourceRoot = Paths.get("src");
        if (!Files.isDirectory(sourceRoot)) {
            return unused;
        }
        String source = readAllSources(sourceRoot);
        for (String key : keys) {
            if (key.startsWith("_meta")) {
                continue;
            }
            // A key is used when it appears inside a Java string literal or is
            // built from a constant prefix; plain substring search is enough to
            // flag dead entries without false negatives.
            if (!source.contains("\"" + key + "\"")) {
                unused.add(key);
            }
        }
        return unused;
    }

    /** Keys that the source passes to {@link I18n#t(String, Object...)} but that no bundle defines. */
    private static Set<String> missingReferencedKeys(Set<String> keys) throws IOException {
        Set<String> missing = new LinkedHashSet<>();
        Path sourceRoot = Paths.get("src");
        if (!Files.isDirectory(sourceRoot)) {
            return missing;
        }
        String source = readAllSources(sourceRoot);
        Matcher matcher = Pattern.compile("I18n\\.t\\(\\s*\"([^\"]+)\"").matcher(source);
        Set<String> referenced = new LinkedHashSet<>();
        while (matcher.find()) {
            referenced.add(matcher.group(1));
        }
        for (String key : referenced) {
            if (!keys.contains(key)) {
                missing.add(key);
            }
        }
        return missing;
    }

    private static String readAllSources(Path sourceRoot) throws IOException {
        StringBuilder all = new StringBuilder();
        try (Stream<Path> paths = Files.walk(sourceRoot)) {
            for (Path path : (Iterable<Path>) paths.filter(p -> p.toString().endsWith(".java"))::iterator) {
                all.append(Files.readString(path, StandardCharsets.UTF_8)).append('\n');
            }
        }
        return all.toString();
    }
}
