package com.aaayq.autolang;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Persistent settings. Values can be edited in-game through AutoLangConfigScreen. */
public final class AutoLangConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("autolang.json");

    public volatile boolean enabled = true;
    public volatile String apiKey = "";
    public volatile String apiUrl = "https://api.openai.com/v1/chat/completions";
    public volatile String model = "gpt-4o-mini";
    public volatile String targetLanguage = "Chinese (Simplified)";

    public void load() {
        if (!Files.isRegularFile(FILE)) {
            return;
        }

        try {
            AutoLangConfig loaded = GSON.fromJson(
                    new String(Files.readAllBytes(FILE), StandardCharsets.UTF_8),
                    AutoLangConfig.class
            );
            if (loaded != null) {
                enabled = loaded.enabled;
                apiKey = valueOrDefault(loaded.apiKey, "");
                apiUrl = valueOrDefault(loaded.apiUrl, "https://api.openai.com/v1/chat/completions");
                model = valueOrDefault(loaded.model, "gpt-4o-mini");
                targetLanguage = valueOrDefault(loaded.targetLanguage, "Chinese (Simplified)");
            }
        } catch (Exception error) {
            AutoLangClient.LOGGER.warn("Could not load AutoLang configuration: {}", error.getClass().getSimpleName());
        }
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, GSON.toJson(this).getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            AutoLangClient.LOGGER.warn("Could not save AutoLang configuration: {}", error.getClass().getSimpleName());
        }
    }

    private static String valueOrDefault(String value, String fallback) {
        return value == null ? fallback : value;
    }
}
