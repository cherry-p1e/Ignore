package violetarchive.item;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.TranslationStore;

/**
 * Server-side item strings. The client never receives a raw translation key.
 *
 * <p>The language files are read once into plain string tables. {@link #plain}
 * looks a string up without the global translator, which makes text that
 * must be byte-for-byte stable (the Resonant Shard, whose rendered stack must
 * still match recipes and stack with other shards) independent of server state.
 */
public final class Translations {
    private static final Pattern ENTRY = Pattern.compile(
            "\"((?:\\\\.|[^\"\\\\])*)\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Map<String, String> ENGLISH = read("/lang/en_us.json");
    private static final Map<String, String> RUSSIAN = read("/lang/ru_ru.json");
    /** One locale per language the plugin ships; every other locale falls back to English. */
    private static final List<Locale> RENDERED = List.of(Locale.US, Locale.forLanguageTag("ru-RU"));

    private final TranslationStore<Component> store;

    public Translations() {
        store = TranslationStore.component(Key.key("violetarchive", "lang"));
        store.defaultLocale(Locale.US);
        fill(ENGLISH, Locale.US);
        fill(ENGLISH, Locale.ENGLISH);
        fill(RUSSIAN, Locale.forLanguageTag("ru-RU"));
        fill(RUSSIAN, Locale.forLanguageTag("ru"));
    }

    public void register() {
        GlobalTranslator.translator().addSource(store);
    }

    public void unregister() {
        GlobalTranslator.translator().removeSource(store);
    }

    public Component render(String key, Locale locale) {
        Locale resolved = locale == null ? Locale.US : locale;
        return GlobalTranslator.render(Component.translatable(key), resolved)
                .decoration(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** The string for {@code key} in the locale's language, English if missing, the key itself as a last resort. */
    public static String plain(String key, Locale locale) {
        Map<String, String> table = locale != null && "ru".equals(locale.getLanguage()) ? RUSSIAN : ENGLISH;
        String value = table.get(key);
        if (value == null) {
            value = ENGLISH.get(key);
        }
        return value == null ? key : value;
    }

    /** One representative locale per shipped language, English first. */
    public static List<Locale> renderedLocales() {
        return RENDERED;
    }

    private void fill(Map<String, String> table, Locale locale) {
        for (Map.Entry<String, String> entry : table.entrySet()) {
            store.register(entry.getKey(), locale, Component.text(entry.getValue()));
        }
    }

    private static Map<String, String> read(String resource) {
        try (InputStream input = Translations.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("Missing translation file " + resource);
            }
            String text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> table = new HashMap<>();
            Matcher matcher = ENTRY.matcher(text);
            while (matcher.find()) {
                table.put(unescape(matcher.group(1)), unescape(matcher.group(2)));
            }
            return Map.copyOf(table);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read " + resource, exception);
        }
    }

    private static String unescape(String value) {
        return value.replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n");
    }
}
