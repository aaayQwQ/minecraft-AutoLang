package com.aaayq.autolang;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Dependency-free settings screen. Also accessible with the K keybinding. */
public final class AutoLangConfigScreen extends Screen {
    private final Screen parent;
    private TextFieldWidget apiKeyField;
    private TextFieldWidget apiUrlField;
    private TextFieldWidget modelField;
    private TextFieldWidget targetField;
    private boolean enabledValue;
    private boolean serverMessagesValue;

    public AutoLangConfigScreen(Screen parent) {
        super(Text.literal("AutoLang - 翻译设置"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = width / 2 - 140;
        int y = 55;
        enabledValue = AutoLangClient.CONFIG.enabled;
        serverMessagesValue = AutoLangClient.CONFIG.translateServerMessages;

        apiKeyField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y, 280, 20, Text.literal("OpenAI API Key")));
        apiKeyField.setMaxLength(512);
        apiKeyField.setText(AutoLangClient.CONFIG.apiKey);

        apiUrlField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 44, 280, 20, Text.literal("API 地址")));
        apiUrlField.setMaxLength(512);
        apiUrlField.setText("https://api.openai.com/v1/chat/completions");
        apiUrlField.setEditable(false);

        modelField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 88, 280, 20, Text.literal("模型名称")));
        modelField.setMaxLength(128);
        modelField.setText(AutoLangClient.CONFIG.model);

        targetField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 132, 280, 20, Text.literal("翻译目标语言")));
        targetField.setMaxLength(64);
        targetField.setText(AutoLangClient.CONFIG.targetLanguage);

        addDrawableChild(ButtonWidget.builder(enabledText(), button -> {
            enabledValue = !enabledValue;
            button.setMessage(enabledText());
        }).dimensions(x, y + 176, 280, 20).build());

        addDrawableChild(ButtonWidget.builder(serverMessagesText(), button -> {
            serverMessagesValue = !serverMessagesValue;
            button.setMessage(serverMessagesText());
        }).dimensions(x, y + 208, 280, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("保存并关闭"), button -> {
            save();
            if (client != null) {
                client.setScreen(parent);
            }
        }).dimensions(x, y + 240, 135, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("取消"), button -> {
            if (client != null) {
                client.setScreen(parent);
            }
        }).dimensions(x + 145, y + 240, 135, 20).build());

        setInitialFocus(apiKeyField);
    }

    private Text enabledText() {
        return Text.literal("自动翻译：" + (enabledValue ? "开启" : "关闭"));
    }

    private Text serverMessagesText() {
        return Text.literal("翻译服务器系统消息：" + (serverMessagesValue ? "开启" : "关闭"));
    }

    private void save() {
        AutoLangConfig config = AutoLangClient.CONFIG;
        config.enabled = enabledValue;
        config.translateServerMessages = serverMessagesValue;
        config.apiKey = apiKeyField.getText().trim();
        config.apiUrl = "https://api.openai.com/v1/chat/completions";
        config.model = nonEmpty(modelField.getText(), "gpt-4o-mini");
        config.targetLanguage = nonEmpty(targetField.getText(), "Chinese (Simplified)");
        config.save();
        AutoLangClient.showStatus(
                config.apiKey.isEmpty() ? "设置已保存，但尚未填写 API Key。" : "设置已保存。",
                config.apiKey.isEmpty() ? net.minecraft.util.Formatting.RED : net.minecraft.util.Formatting.GREEN
        );
    }

    private static String nonEmpty(String value, String fallback) {
        String trimmed = value == null ? "" : value.trim();
        return trimmed.isEmpty() ? fallback : trimmed;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        super.render(context, mouseX, mouseY, delta);

        int x = width / 2 - 140;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 20, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, "粘贴 API Key；按 K 可随时重新打开此设置。", x, 31, 0xFFFF55);
        context.drawTextWithShadow(textRenderer, "OpenAI API Key", x, 43, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer, "API 地址（安全锁定为 OpenAI 官方）", x, 87, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer, "模型名称", x, 131, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer, "翻译目标语言", x, 175, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer, "默认关闭，避免发送服务器通知中的私人信息。", x, 222, 0xAAAAAA);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
