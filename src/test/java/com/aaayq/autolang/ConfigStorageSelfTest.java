package com.aaayq.autolang;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;

/** Cross-platform smoke test for replacement and verification of config files. */
public final class ConfigStorageSelfTest {
    private ConfigStorageSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("autolang-config-test-");
        Path directory = root.resolve("nested").resolve("config");
        Path file = directory.resolve("autolang.json");

        byte[] first = "{\"apiKey\":\"first\"}"
                .getBytes(StandardCharsets.UTF_8);
        byte[] second = "{\"apiKey\":\"第二个密钥\"}"
                .getBytes(StandardCharsets.UTF_8);

        try {
            AutoLangConfig.writeConfigFile(file, first);
            require(Arrays.equals(first, Files.readAllBytes(file)),
                    "initial save");

            AutoLangConfig.writeConfigFile(file, second);
            require(Arrays.equals(second, Files.readAllBytes(file)),
                    "replacement save");

            try (Stream<Path> entries = Files.list(directory)) {
                require(entries.count() == 1, "temporary file cleanup");
            }

            System.out.println("ConfigStorageSelfTest: PASS");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
            Files.deleteIfExists(directory.getParent());
            Files.deleteIfExists(root);
        }
    }

    private static void require(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError("Failed: " + name);
        }
    }
}
