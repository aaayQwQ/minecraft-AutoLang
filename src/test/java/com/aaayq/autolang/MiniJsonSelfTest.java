package com.aaayq.autolang;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Dependency-free tests for the built-in JSON codec. */
public final class MiniJsonSelfTest {
    private MiniJsonSelfTest() {
    }

    public static void main(String[] args) {
        Map<String, Object> source = new LinkedHashMap<String, Object>();
        source.put("enabled", Boolean.TRUE);
        source.put("language", "简体中文");
        source.put("quote", "line1\n\"line2\"");
        source.put("values", Arrays.asList(
                "hello", Integer.valueOf(120), Boolean.FALSE, null));

        String encoded = MiniJson.stringify(source);
        Map<String, Object> decoded =
                MiniJson.object(MiniJson.parse(encoded));

        require(MiniJson.bool(decoded.get("enabled"), false),
                "boolean round-trip");
        require("简体中文".equals(decoded.get("language")),
                "Unicode round-trip");
        require("line1\n\"line2\"".equals(decoded.get("quote")),
                "escaped string round-trip");
        require(decoded.get("values") instanceof java.util.List,
                "array parsing");
        require(((java.util.List<?>) decoded.get("values")).size() == 4,
                "array length");

        Map<String, Object> api = MiniJson.object(MiniJson.parse(
                "{\"choices\":[{\"message\":{\"content\":\"你好，世界\"}}]}"));
        Map<String, Object> choice = MiniJson.object(
                ((java.util.List<?>) api.get("choices")).get(0));
        Map<String, Object> message = MiniJson.object(choice.get("message"));
        require("你好，世界".equals(message.get("content")),
                "OpenAI response parsing");

        BigDecimal large = (BigDecimal) MiniJson.parse(
                "1234567890123456789012345678901234567890");
        require(large.toPlainString().equals(
                "1234567890123456789012345678901234567890"),
                "large integer precision");

        expectInvalid("{\"ok\":true} trailing", "trailing data");
        expectInvalid("01", "leading zero");
        expectInvalid("1.", "fraction without digits");
        expectInvalid("1e", "exponent without digits");
        expectInvalid("[1,]", "trailing array comma");
        expectInvalid("{\"a\":}", "missing object value");
        expectInvalid("{\"a\":\"line\nbreak\"}",
                "unescaped control character");

        boolean nonFiniteRejected = false;
        try {
            MiniJson.stringify(Double.valueOf(Double.NaN));
        } catch (IllegalArgumentException expected) {
            nonFiniteRejected = true;
        }
        require(nonFiniteRejected, "non-finite number rejection");

        System.out.println("MiniJsonSelfTest: PASS");
    }

    private static void expectInvalid(String value, String name) {
        try {
            MiniJson.parse(value);
            throw new AssertionError("Accepted invalid JSON: " + name);
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    private static void require(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError("Failed: " + name);
        }
    }
}
