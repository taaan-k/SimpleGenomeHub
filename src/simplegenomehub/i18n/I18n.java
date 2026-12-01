package simplegenomehub.i18n;

import simplegenomehub.config.SimpleGenomeHubConfig;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Small runtime layer that maps translation keys to the text of the selected
 * language. Text lives in {@code src/simplegenomehub/i18n/<language>.json} and
 * travels inside the application jar.
 *
 * <p>Rules that keep the migration honest:</p>
 * <ul>
 *   <li>{@link #t(String)} never throws: a missing key falls back to English,
 *       then to the key itself, and is logged once.</li>
 *   <li>Placeholders are named ({@code {count}}, {@code {name}}) so translated
 *       sentences may reorder them freely.</li>
 *   <li>The language choice is persisted in the existing
 *       {@code ~/.SimpleGenomeHub/SimpleGenomeHub.config} file.</li>
 * </ul>
 */
public final class I18n {

    /** English keys are authoritative; every other bundle falls back to them. */
    public static final String ENGLISH = "en";
    /** Simplified Chinese. */
    public static final String CHINESE = "zh-CN";

    /** Configuration property that stores the selected language. */
    public static final String LANGUAGE_PROPERTY = "ui.language";

    private static final String[] SUPPORTED_LANGUAGES = {ENGLISH, CHINESE};

    private static final Logger logger = Logger.getLogger(I18n.class.getName());

    private static final Map<String, LanguageBundle> BUNDLES = new LinkedHashMap<>();
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Set<String> WARNED_MISSING_KEYS = ConcurrentHashMap.newKeySet();

    private static volatile String currentLanguage = ENGLISH;
    private static volatile boolean initialized;

    private I18n() {
    }

    /** Loads the language files once and restores the persisted language. */
    public static void initialize() {
        if (initialized) {
            return;
        }
        synchronized (I18n.class) {
            if (initialized) {
                return;
            }
            loadBundles();
            String configured = configuredLanguage();
            String resolved = normalize(configured);
            if (resolved == null || !BUNDLES.containsKey(resolved)) {
                resolved = defaultLanguage();
            }
            currentLanguage = resolved;
            initialized = true;
        }
    }

    private static void loadBundles() {
        for (String code : SUPPORTED_LANGUAGES) {
            try {
                BUNDLES.put(code, LanguageBundle.load(code));
            } catch (IOException | RuntimeException ex) {
                logger.log(Level.SEVERE, "Failed to load language bundle '" + code + "'", ex);
            }
        }
        if (!BUNDLES.containsKey(ENGLISH)) {
            logger.severe("English language bundle is missing; the UI will show translation keys.");
        }
    }

    private static String configuredLanguage() {
        try {
            return SimpleGenomeHubConfig.getInstance().getProperty(LANGUAGE_PROPERTY);
        } catch (Throwable ex) {
            // Configuration is optional here: a broken config must not stop the UI.
            logger.log(Level.FINE, "Could not read the configured language", ex);
            return null;
        }
    }

    private static String defaultLanguage() {
        // Keep the historical English default until the translation coverage of
        // the secondary surfaces is complete; the toggle persists the choice.
        return ENGLISH;
    }

    /**
     * Normalizes supported language tags ({@code zh}, {@code zh_CN},
     * {@code zh-CN}, {@code en}, {@code en-US}) to a bundle name.
     *
     * @return the bundle name, or {@code null} when the value is not supported
     */
    public static String normalize(String languageTag) {
        if (languageTag == null) {
            return null;
        }
        String value = languageTag.trim().replace('_', '-').toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return null;
        }
        if (value.startsWith("zh")) {
            return CHINESE;
        }
        if (value.startsWith("en")) {
            return ENGLISH;
        }
        return null;
    }

    /** The language currently shown. */
    public static String language() {
        initialize();
        return currentLanguage;
    }

    /** True when the UI currently uses the given language bundle. */
    public static boolean isLanguage(String code) {
        return language().equals(normalize(code));
    }

    /** The other supported language (used by the toggle button). */
    public static String otherLanguage() {
        initialize();
        for (String code : SUPPORTED_LANGUAGES) {
            if (!code.equals(currentLanguage)) {
                return code;
            }
        }
        return ENGLISH;
    }

    public static List<String> supportedLanguages() {
        List<String> codes = new ArrayList<>();
        for (String code : SUPPORTED_LANGUAGES) {
            if (BUNDLES.containsKey(code)) {
                codes.add(code);
            }
        }
        return codes;
    }

    /** Name of a language as written in that language ("English", "中文"). */
    public static String languageName(String code) {
        initialize();
        String normalized = normalize(code);
        if (normalized == null) {
            return code == null ? "" : code;
        }
        LanguageBundle bundle = BUNDLES.get(normalized);
        if (bundle != null) {
            String name = bundle.text("_meta.name");
            if (name != null && !name.trim().isEmpty()) {
                return name;
            }
        }
        return normalized;
    }

    /** Switches the language, remembers the choice and notifies the UI. */
    public static void setLanguage(String code) {
        initialize();
        String normalized = normalize(code);
        if (normalized == null) {
            logger.warning("Unsupported language: " + code);
            return;
        }
        boolean changed;
        synchronized (I18n.class) {
            if (normalized.equals(currentLanguage)) {
                return;
            }
            if (!BUNDLES.containsKey(normalized)) {
                logger.warning("Language bundle is not available: " + normalized);
                return;
            }
            currentLanguage = normalized;
            changed = true;
            persistLanguage(normalized);
        }
        if (changed) {
            fireLanguageChanged();
        }
    }

    private static void persistLanguage(String code) {
        try {
            SimpleGenomeHubConfig.getInstance().setProperty(LANGUAGE_PROPERTY, code);
        } catch (Throwable ex) {
            logger.log(Level.WARNING, "Failed to persist the selected language", ex);
        }
    }

    /** Registers a callback that runs after every successful language switch. */
    public static void addLanguageListener(Runnable listener) {
        if (listener != null) {
            LISTENERS.add(listener);
        }
    }

    public static void removeLanguageListener(Runnable listener) {
        LISTENERS.remove(listener);
    }

    private static void fireLanguageChanged() {
        for (Runnable listener : LISTENERS) {
            try {
                listener.run();
            } catch (RuntimeException ex) {
                logger.log(Level.WARNING, "A language listener failed", ex);
            }
        }
    }

    /**
     * Looks up {@code key}. Named placeholders are supplied as
     * {@code name, value} pairs: {@code t("main.status.loaded", "count", 3)}.
     */
    public static String t(String key, Object... nameValuePairs) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        initialize();
        String text = lookup(key);
        if (text == null) {
            if (WARNED_MISSING_KEYS.add(key)) {
                logger.warning("Missing translation key: " + key);
            }
            return key;
        }
        if (nameValuePairs == null || nameValuePairs.length == 0) {
            return text;
        }
        if (nameValuePairs.length % 2 != 0) {
            logger.warning("Placeholder values for '" + key + "' must be name/value pairs");
        }
        String result = text;
        for (int i = 0; i + 1 < nameValuePairs.length; i += 2) {
            String name = String.valueOf(nameValuePairs[i]);
            String value = String.valueOf(nameValuePairs[i + 1]);
            result = result.replace("{" + name + "}", value);
        }
        return result;
    }

    private static String lookup(String key) {
        LanguageBundle bundle = BUNDLES.get(currentLanguage);
        if (bundle != null) {
            String text = bundle.text(key);
            if (text != null) {
                return text;
            }
        }
        LanguageBundle english = BUNDLES.get(ENGLISH);
        return english != null ? english.text(key) : null;
    }

    /** Exposed for tests: whether a key is defined in the given bundle. */
    static boolean hasKey(String code, String key) {
        initialize();
        LanguageBundle bundle = BUNDLES.get(normalize(code));
        return bundle != null && bundle.text(key) != null;
    }

    /** Exposed for {@link I18nCheck}. */
    static Map<String, String> texts(String code) {
        initialize();
        LanguageBundle bundle = BUNDLES.get(normalize(code));
        return bundle == null ? new LinkedHashMap<>() : bundle.texts();
    }
}
