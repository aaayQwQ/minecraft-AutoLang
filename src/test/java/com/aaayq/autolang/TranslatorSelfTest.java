package com.aaayq.autolang;

/** Regression tests for target-language detection. */
public final class TranslatorSelfTest {
    private TranslatorSelfTest() {
    }

    public static void main(String[] args) {
        String chinese = "这是一个用于验证自动翻译目标语言判断的中文消息";
        String mixedMostlyChinese = "这是一条中文消息，应该跳过翻译 hello";
        String mixedMostlyEnglish = "这是一个中文消息 hello world today";

        require(Translator.isAlreadyTargetLanguage(
                chinese, "Chinese (Simplified)"), "Chinese text is detected");
        require(Translator.isAlreadyTargetLanguage(
                mixedMostlyChinese, "中文"), "mostly Chinese text is detected");
        require(!Translator.isAlreadyTargetLanguage(
                mixedMostlyEnglish, "Chinese"), "mostly English text is not skipped");
        require(!Translator.isAlreadyTargetLanguage(
                chinese, "English"), "non-Chinese target is not filtered");
        require(!Translator.isAlreadyTargetLanguage(
                "This is an English sentence.", "Chinese"),
                "English text is not detected as Chinese");

        System.out.println("TranslatorSelfTest: PASS");
    }

    private static void require(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError("Failed: " + name);
        }
    }
}
