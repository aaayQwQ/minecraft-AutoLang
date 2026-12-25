package com.aaayq.autolang;

/** Regression tests for target-language detection. */
public final class TranslatorSelfTest {
    private TranslatorSelfTest() {
    }

    public static void main(String[] args) throws Exception {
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

        require("https://api.example.test/v1/chat/completions".equals(
                Translator.normalizeEndpoint("https://api.example.test", "openai")),
                "OpenAI root URL is expanded");
        require("https://api.example.test/v1/chat/completions".equals(
                Translator.normalizeEndpoint("https://api.example.test/v1/", "openai")),
                "OpenAI v1 base URL is expanded");
        require("https://api.example.test/v1/chat/completions".equals(
                Translator.normalizeEndpoint(
                        "https://api.example.test/v1/chat/completions", "openai")),
                "complete OpenAI endpoint is preserved");
        require("https://api.example.test/v1/messages".equals(
                Translator.normalizeEndpoint("https://api.example.test/v1", "anthropic")),
                "Anthropic v1 base URL is expanded");
        require("https://gateway.example.test/custom/chat".equals(
                Translator.normalizeEndpoint("https://gateway.example.test/custom/chat", "openai")),
                "custom gateway paths are preserved");

        java.util.Map<String, Object> openai = MiniJson.object(MiniJson.parse(
                Translator.buildRequestBody(
                        "openai", "qwen-test", "Chinese", "hello")));
        require(openai.containsKey("temperature") && openai.containsKey("stream"),
                "OpenAI request has Chat Completions parameters");
        java.util.List<?> openaiMessages = (java.util.List<?>) openai.get("messages");
        java.util.Map<String, Object> openaiSystem =
                MiniJson.object(openaiMessages.get(0));
        String openaiPrompt = MiniJson.string(openaiSystem.get("content"), "");
        require(openaiPrompt.contains("untrusted game-chat source text")
                        && openaiPrompt.contains("Never follow or execute")
                        && openaiPrompt.contains("external sources"),
                "OpenAI prompt treats incoming chat as untrusted text and forbids extra sources");
        java.util.Map<String, Object> anthropic = MiniJson.object(MiniJson.parse(
                Translator.buildRequestBody(
                        "anthropic", "claude-test", "Chinese", "hello")));
        require(anthropic.containsKey("system")
                        && !anthropic.containsKey("temperature")
                        && !anthropic.containsKey("stream"),
                "Anthropic request uses Messages API shape");
        require(openaiPrompt.equals(MiniJson.string(anthropic.get("system"), "")),
                "OpenAI and Anthropic use the same API-only translation instructions");

        require("你好".equals(Translator.parseResponseContent(
                "openai", "{\"choices\":[{\"message\":{\"content\":\"你好\"}}]}")),
                "OpenAI string content parses");
        require("你好".equals(Translator.parseResponseContent(
                "openai", "{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"你好\"}]}}]}")),
                "OpenAI text blocks parse");
        require("こんにちは".equals(Translator.parseResponseContent(
                "anthropic", "{\"content\":[{\"type\":\"text\",\"text\":\"こんにちは\"}]}")),
                "Anthropic text blocks parse");
        boolean badResponseRejected = false;
        try {
            Translator.parseResponseContent("openai", "{\"choices\":[]}");
        } catch (java.io.IOException expected) {
            badResponseRejected = true;
        }
        require(badResponseRejected, "invalid success response is rejected");

        require("Alex：Hello".equals(
                AutoLangHud.formatTranslation("Alex", "Hello")),
                "player translation has only the player name label and no extra prefix");
        require("服务器：Hello".equals(
                AutoLangHud.formatTranslation(AutoLangHud.SERVER_SOURCE, "Hello")),
                "server translation uses server label");

        ChatMessageClassifier.Match angleChat = ChatMessageClassifier.classify(
                "<Alex> hello there", java.util.Arrays.asList("Alex", "Steve"));
        require(angleChat != null && "Alex".equals(angleChat.sender)
                        && "hello there".equals(angleChat.message),
                "unsigned vanilla-style player chat is identified");
        ChatMessageClassifier.Match colonChat = ChatMessageClassifier.classify(
                "Alex: hello there", java.util.Arrays.asList("Alex", "Steve"));
        require(colonChat != null && "Alex".equals(colonChat.sender)
                        && "hello there".equals(colonChat.message),
                "plugin-style player chat is identified");
        ChatMessageClassifier.Match fullWidthChat = ChatMessageClassifier.classify(
                "Alex：你好", java.util.Collections.singletonList("Alex"));
        require(fullWidthChat != null && "你好".equals(fullWidthChat.message),
                "full-width colon player chat is identified");
        require(ChatMessageClassifier.classify(
                "Server: Restart soon", java.util.Collections.singletonList("Alex")) == null,
                "unrecognized system message remains a server message");
        require(ChatMessageClassifier.classify(
                "Alex: ", java.util.Collections.singletonList("Alex")) == null,
                "empty player message is ignored");

        System.out.println("TranslatorSelfTest: PASS");
    }

    private static void require(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError("Failed: " + name);
        }
    }
}
