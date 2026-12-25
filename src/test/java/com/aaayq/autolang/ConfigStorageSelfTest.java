package com.aaayq.autolang;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Exercises read-only loading, hot reload, and last-known-good behavior. */
public final class ConfigStorageSelfTest {
    private ConfigStorageSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("autolang-config-test");
        Path file = directory.resolve("autolang.json");
        try {
            AutoLangConfig config = new AutoLangConfig(file);
            config.load();

            require("missing".equals(config.getLoadState()), "missing config state");
            require(!Files.exists(file), "loading does not create the config file");
            require(config.snapshot().translatePlayerMessages, "player default enabled");
            require(!config.snapshot().translateServerMessages, "server default disabled");
            require(config.snapshot().hudX == 8 && config.snapshot().hudY == 8,
                    "HUD position defaults to eight pixels from top-left");

            write(file, "{"
                    + "\"translatePlayerMessages\":false,"
                    + "\"translateServerMessages\":true,"
                    + "\"protocol\":\"openai\","
                    + "\"apiKey\":\"test-key\","
                    + "\"apiUrl\":\"https://api.example.test/v1\","
                    + "\"model\":\"test-model\","
                    + "\"targetLanguage\":\"Japanese\","
                    + "\"hudX\":34,"
                    + "\"hudY\":56"
                    + "}");
            config.reloadIfChanged();

            AutoLangConfig.Settings valid = config.snapshot();
            require("loaded".equals(config.getLoadState()), "valid config loads");
            require(!valid.translatePlayerMessages && valid.translateServerMessages,
                    "both translation switches load");
            require("test-key".equals(valid.apiKey)
                            && "test-model".equals(valid.model)
                            && "Japanese".equals(valid.targetLanguage),
                    "API fields load");
            require(valid.hudX == 34 && valid.hudY == 56,
                    "HUD coordinates load from JSON");

            write(file, "{ invalid json");
            config.reloadIfChanged();
            require("error".equals(config.getLoadState()), "invalid config state visible");
            require(config.snapshot() == valid, "invalid config keeps last valid snapshot");
            require(!config.getLastLoadError().isEmpty(), "invalid config diagnostic exists");

            config.reloadIfChanged();
            require(config.snapshot() == valid, "unchanged invalid config is not applied");

            write(file, "{"
                    + "\"translatePlayerMessages\":true,"
                    + "\"translateServerMessages\":false,"
                    + "\"protocol\":\"anthropic\","
                    + "\"apiKey\":\"replacement-key\","
                    + "\"apiUrl\":\"https://api.example.test\","
                    + "\"model\":\"claude-test\""
                    + "}");
            config.reloadIfChanged();
            require("loaded".equals(config.getLoadState()), "corrected config reloads");
            require("anthropic".equals(config.snapshot().protocol)
                            && "replacement-key".equals(config.snapshot().apiKey),
                    "new settings replace the old snapshot");

            Files.delete(file);
            config.reloadIfChanged();
            require("missing".equals(config.getLoadState()), "removed config resets to defaults");
            require(config.snapshot().apiKey.isEmpty(), "removed config clears credentials");
            require(!Files.exists(file), "reload never recreates a removed config");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
        }
        System.out.println("ConfigStorageSelfTest: PASS");
    }

    private static void write(Path file, String value) throws Exception {
        Files.write(file, value.getBytes(StandardCharsets.UTF_8));
    }

    private static void require(boolean condition, String name) {
        if (!condition) throw new AssertionError("Failed: " + name);
    }
}
