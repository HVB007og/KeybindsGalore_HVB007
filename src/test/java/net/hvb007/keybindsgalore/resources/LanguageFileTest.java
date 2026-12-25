package net.hvb007.keybindsgalore.resources;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The build does not validate en_us.json, and a missing key only shows up as raw text in game.
// These tests catch both problems at build time.
class LanguageFileTest {
    private static final Path LANG = Path.of("src/main/resources/assets/keybindsgalore/lang/en_us.json");
    private static final Path SOURCE = Path.of("src/main/java");
    private static final Pattern KEY_LITERAL = Pattern.compile("\"((?:[a-z_]+)\\.keybindsgalore\\.[a-zA-Z0-9_.]+)\"");

    @Test
    void languageFileParsesAsJsonObject() throws IOException {
        JsonObject lang = JsonParser.parseString(Files.readString(LANG, StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(lang.size() > 0, "en_us.json has no entries");
    }

    @Test
    void everyTranslationKeyUsedInSourceExists() throws IOException {
        JsonObject lang = JsonParser.parseString(Files.readString(LANG, StandardCharsets.UTF_8)).getAsJsonObject();
        Set<String> used = new TreeSet<>();
        try (Stream<Path> files = Files.walk(SOURCE)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                Matcher m = KEY_LITERAL.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (m.find()) {
                    used.add(m.group(1));
                }
            }
        }
        Set<String> missing = new TreeSet<>();
        for (String key : used) {
            if (!lang.has(key)) {
                missing.add(key);
            }
        }
        assertTrue(!used.isEmpty(), "found no translation keys in source; the scan pattern is wrong");
        assertEquals(Set.of(), missing, "translation keys used in source but missing from en_us.json");
    }
}
