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
    private ButtonWidget enabledButton;

    public AutoLangConfigScreen(Screen parent) {
        super(Text.literal("AutoLang"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = width / 2 - 125;
        int y = 55;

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

        enabledButton = addDrawableChild(ButtonWidget.builder(enabledText(), button -> {
            AutoLangClient.CONFIG.enabled = !AutoLangClient.CONFIG.enabled;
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
        return Text.literal("Translation: " + (AutoLangClient.CONFIG.enabled ? "ON" : "OFF"));
    }

    private void save() {
        AutoLangClient.CONFIG.apiKey = apiKeyField.getText().trim();
        AutoLangClient.CONFIG.apiUrl = apiUrlField.getText().trim();
        AutoLangClient.CONFIG.model = modelField.getText().trim();
        AutoLangClient.CONFIG.targetLanguage = targetField.getText().trim();
        AutoLangClient.CONFIG.save();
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
