package simplegenomehub.i18n;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * One language file from {@code /simplegenomehub/i18n/}, flattened to
 * {@code dot.separated.key -> text}.
 *
 * <p>Nested JSON keeps the files readable; lookups always use the flattened
 * keys, which also keeps the key names identical to what the checker and the
 * lint tooling report.</p>
 *
 * <p>The reader is strict on purpose: a duplicate key (for example {@code title}
 * used once as text and once as a group) would otherwise silently drop one of
 * the values. JSON objects cannot hold the same name twice, so the loader fails
 * loudly instead.</p>
 */
final class LanguageBundle {

    private final String code;
    private final Map<String, String> texts;

    private LanguageBundle(String code, Map<String, String> texts) {
        this.code = code;
        this.texts = texts;
    }

    static LanguageBundle load(String code) throws IOException {
        String resource = "/simplegenomehub/i18n/" + code + ".json";
        try (InputStream in = LanguageBundle.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Missing language resource " + resource);
            }
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8);
                 JsonReader json = new JsonReader(reader)) {
                json.setLenient(false);
                Map<String, String> flattened = new LinkedHashMap<>();
                Set<String> usedPaths = new HashSet<>();
                if (json.peek() != JsonToken.BEGIN_OBJECT) {
                    throw new IOException("Language resource " + resource + " is not a JSON object");
                }
                readObject(json, "", flattened, usedPaths, resource);
                return new LanguageBundle(code, Collections.unmodifiableMap(flattened));
            }
        }
    }

    private static void readObject(JsonReader json,
                                   String prefix,
                                   Map<String, String> target,
                                   Set<String> usedPaths,
                                   String resource) throws IOException {
        json.beginObject();
        while (json.hasNext()) {
            String name = json.nextName();
            String key = prefix.isEmpty() ? name : prefix + "." + name;
            switch (json.peek()) {
                case BEGIN_OBJECT:
                    if (!usedPaths.add(key)) {
                        throw new IOException("Duplicate key '" + key + "' in " + resource);
                    }
                    readObject(json, key, target, usedPaths, resource);
                    break;
                case BEGIN_ARRAY:
                    // Arrays are not used by the language files; skip them so a
                    // stray array cannot break the bundle.
                    json.skipValue();
                    usedPaths.add(key);
                    break;
                case NULL:
                    json.nextNull();
                    usedPaths.add(key);
                    break;
                default:
                    String value = json.nextString();
                    if (!usedPaths.add(key)) {
                        throw new IOException("Duplicate key '" + key + "' in " + resource);
                    }
                    target.put(key, value);
                    break;
            }
        }
        json.endObject();
    }

    String code() {
        return code;
    }

    Map<String, String> texts() {
        return texts;
    }

    String text(String key) {
        return texts.get(key);
    }
}
