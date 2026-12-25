package com.aaayq.autolang;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Persistent settings stored as JSON using only Java standard-library I/O. */
public final class AutoLangConfig {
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
            Map<String, Object> values = MiniJson.object(
                    MiniJson.parse(new String(Files.readAllBytes(FILE), StandardCharsets.UTF_8))
            );
            enabled = MiniJson.bool(values.get("enabled"), true);
            apiKey = MiniJson.string(values.get("apiKey"), "");
            apiUrl = MiniJson.string(values.get("apiUrl"), "https://api.openai.com/v1/chat/completions");
            model = MiniJson.string(values.get("model"), "gpt-4o-mini");
            targetLanguage = MiniJson.string(values.get("targetLanguage"), "Chinese (Simplified)");
        } catch (Exception error) {
            AutoLangClient.LOGGER.warning("Could not load AutoLang configuration: " + error.getMessage());
        }
    }

    public void save() {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        values.put("enabled", Boolean.valueOf(enabled));
        values.put("apiKey", apiKey == null ? "" : apiKey);
        values.put("apiUrl", apiUrl == null ? "" : apiUrl);
        values.put("model", model == null ? "" : model);
        values.put("targetLanguage", targetLanguage == null ? "" : targetLanguage);

        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, MiniJson.stringify(values).getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            AutoLangClient.LOGGER.warning("Could not save AutoLang configuration: " + error.getMessage());
        }
    }
}
