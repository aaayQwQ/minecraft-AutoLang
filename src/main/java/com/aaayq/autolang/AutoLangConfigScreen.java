package com.aaayq.autolang;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** A dependency-free settings screen opened from Mod Menu. */
public final class AutoLangConfigScreen extends Screen {
    private final Screen parent;
    private TextFieldWidget apiKeyField;
    private TextFieldWidget apiUrlField;
    private TextFieldWidget modelField;
    private TextFieldWidget targetField;
    private boolean enabledValue;

    public AutoLangConfigScreen(Screen parent) {
        super(Text.literal("AutoLang"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = width / 2 - 125;
        int y = 55;
        enabledValue = AutoLangClient.CONFIG.enabled;

        apiKeyField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y, 250, 20, Text.literal("API key")));
        apiKeyField.setMaxLength(512);
        apiKeyField.setText(AutoLangClient.CONFIG.apiKey);

        apiUrlField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 44, 250, 20, Text.literal("API URL")));
        apiUrlField.setMaxLength(512);
        apiUrlField.setText(AutoLangClient.CONFIG.apiUrl);

        modelField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 88, 250, 20, Text.literal("Model")));
        modelField.setMaxLength(128);
        modelField.setText(AutoLangClient.CONFIG.model);

        targetField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 132, 250, 20, Text.literal("Target language")));
        targetField.setMaxLength(64);
        targetField.setText(AutoLangClient.CONFIG.targetLanguage);

        addDrawableChild(ButtonWidget.builder(enabledText(), button -> {
            enabledValue = !enabledValue;
            button.setMessage(enabledText());
        }).dimensions(x, y + 176, 250, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Save & close"), button -> {
            save();
            if (client != null) {
                client.setScreen(parent);
            }
        }).dimensions(x, y + 208, 120, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"), button -> {
            if (client != null) {
                client.setScreen(parent);
            }
        }).dimensions(x + 130, y + 208, 120, 20).build());

        setInitialFocus(apiKeyField);
    }

    private Text enabledText() {
        return Text.literal("Translation: " + (enabledValue ? "ON" : "OFF"));
    }

    private void save() {
        AutoLangConfig config = AutoLangClient.CONFIG;
        config.enabled = enabledValue;
        config.apiKey = apiKeyField.getText().trim();
        config.apiUrl = nonEmpty(apiUrlField.getText(), "https://api.openai.com/v1/chat/completions");
        config.model = nonEmpty(modelField.getText(), "gpt-4o-mini");
        config.targetLanguage = nonEmpty(targetField.getText(), "Chinese (Simplified)");
        config.save();
    }

    private static String nonEmpty(String value, String fallback) {
        String trimmed = value == null ? "" : value.trim();
        return trimmed.isEmpty() ? fallback : trimmed;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        super.render(context, mouseX, mouseY, delta);

        int x = width / 2 - 125;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 20, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, "OpenAI API key", x, 43, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer, "Chat Completions URL", x, 87, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer, "Model", x, 131, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer, "Translate into", x, 175, 0xA0A0A0);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
