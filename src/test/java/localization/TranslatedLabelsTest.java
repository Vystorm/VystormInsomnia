package localization;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** Labels players see on items, buttons and menu titles must not stay English in the other languages. */
class TranslatedLabelsTest {
    private static final List<String> LANGUAGES = List.of("de", "fr", "it", "pt_br", "es", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");
    private static final List<String> LABELS = List.of("dream.exit_tool", "sleep_choice.chat_settings",
            "sleep_choice.nap_title");
    // "Fatigue" is also French, so the fatigue labels are checked in the Italian test below.

    private static YamlConfiguration load(String code) throws Exception {
        try (InputStream input = TranslatedLabelsTest.class.getClassLoader().getResourceAsStream("lang/" + code + ".yml")) {
            assertNotNull(input, code);
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            return yaml;
        }
    }

    @Test void itemButtonAndTitleLabelsAreTranslated() throws Exception {
        YamlConfiguration en = load("en");
        for (String code : LANGUAGES) {
            YamlConfiguration lang = load(code);
            for (String key : LABELS) {
                assertNotNull(en.getString(key), key);
                assertNotEquals(en.getString(key), lang.getString(key), code + ": " + key + " is still English");
            }
        }
    }

    @Test void italianNoLongerMixesInEnglishWords() throws Exception {
        YamlConfiguration it = load("it");
        for (String key : it.getKeys(true)) {
            if (!it.isString(key) || key.startsWith("commands.")) continue;
            String value = it.getString(key);
            for (String word : List.of("Fatigue", "Dream Realm", "Dream Pouch", "Realm da sogno", "[Settings]"))
                assertFalse(value.contains(word), "it.yml " + key + " contains English '" + word + "': " + value);
        }
    }
}
