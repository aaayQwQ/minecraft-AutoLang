package com.aaayq.autolang;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** In-game settings screen opened with the K key. */
public final class AutoLangConfigScreen extends Screen {
    private final Screen parent;
    private TextFieldWidget apiKeyField;
    private TextFieldWidget apiUrlField;
    private TextFieldWidget modelField;
    private TextFieldWidget targetField;
    private boolean playerMessages;
    private boolean serverMessages;
    private String saveError = "";

    public AutoLangConfigScreen(Screen parent) {
        super(Text.literal("AutoLang - 翻译设置"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = width / 2 - 140;
        int y = 45;
        AutoLangConfig config = AutoLangClient.CONFIG;

        playerMessages = config.translatePlayerMessages;
        serverMessages = config.translateServerMessages;

        apiKeyField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y, 280, 20,
                Text.literal("API Key")));
        apiKeyField.setMaxLength(512);
        apiKeyField.setText(config.apiKey);

        apiUrlField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 38, 280, 20,
                Text.literal("API 地址")));
        apiUrlField.setMaxLength(512);
        apiUrlField.setText(config.apiUrl);

        modelField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 76, 280, 20,
                Text.literal("模型名称")));
        modelField.setMaxLength(128);
        modelField.setText(config.model);

        targetField = addDrawableChild(new TextFieldWidget(
                textRenderer, x, y + 114, 280, 20,
                Text.literal("目标语言")));
        targetField.setMaxLength(64);
        targetField.setText(config.targetLanguage);

        addDrawableChild(ButtonWidget.builder(playerText(), button -> {
            playerMessages = !playerMessages;
            button.setMessage(playerText());
        }).dimensions(x, y + 151, 280, 20).build());

        addDrawableChild(ButtonWidget.builder(serverText(), button -> {
            serverMessages = !serverMessages;
            button.setMessage(serverText());
        }).dimensions(x, y + 177, 280, 20).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("保存并关闭"), button -> {
                    if (save() && client != null) {
                        client.setScreen(parent);
                    }
                }).dimensions(x, y + 211, 135, 20).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("取消"), button -> {
                    if (client != null) {
                        client.setScreen(parent);
                    }
                }).dimensions(x + 145, y + 211, 135, 20).build());

        setInitialFocus(apiKeyField);
    }

    private Text playerText() {
        return Text.literal((playerMessages ? "[x] " : "[ ] ")
                + "翻译玩家聊天消息");
    }

    private Text serverText() {
        return Text.literal((serverMessages ? "[x] " : "[ ] ")
                + "翻译服务器系统消息");
    }

    private boolean save() {
        AutoLangConfig config = AutoLangClient.CONFIG;
        config.translatePlayerMessages = playerMessages;
        config.translateServerMessages = serverMessages;
        config.apiKey = apiKeyField.getText().trim();
        config.apiUrl = apiUrlField.getText().trim();
        config.model = nonEmpty(modelField.getText(), "gpt-4o-mini");
        config.targetLanguage = nonEmpty(
                targetField.getText(), "Chinese (Simplified)");
        if (!config.save()) {
            saveError = "保存失败：" + config.getLastSaveError()
                    + "；位置：" + AutoLangConfig.getConfigFile().toAbsolutePath();
            return false;
        }

        saveError = "";
        AutoLangClient.showStatus(
                "设置已保存。玩家消息：" + (playerMessages ? "开启" : "关闭")
                        + "；服务器消息：" + (serverMessages ? "开启" : "关闭"),
                net.minecraft.util.Formatting.GREEN);
        return true;
    }

    private static String nonEmpty(String value, String fallback) {
        String text = value == null ? "" : value.trim();
        return text.isEmpty() ? fallback : text;
    }

    @Override
    public void render(
            DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        super.render(context, mouseX, mouseY, delta);

        int x = width / 2 - 140;
        context.drawCenteredTextWithShadow(
                textRenderer, title, width / 2, 12, 0xFFFFFF);
        context.drawTextWithShadow(
                textRenderer, "按 K 打开设置。API 信息以明文保存。",
                x, 25, 0xFFFF55);
        context.drawTextWithShadow(
                textRenderer, "API Key", x, 33, 0xA0A0A0);
        context.drawTextWithShadow(
                textRenderer, "API 地址（必须使用 HTTPS）", x, 71, 0xA0A0A0);
        context.drawTextWithShadow(
                textRenderer, "模型名称", x, 109, 0xA0A0A0);
        context.drawTextWithShadow(
                textRenderer, "目标语言", x, 147, 0xA0A0A0);
        context.drawTextWithShadow(
                textRenderer, "配置位置：Fabric config/autolang.json",
                x, height - 18, 0xA0A0A0);
        if (!saveError.isEmpty()) {
            context.drawTextWithShadow(
                    textRenderer, saveError, x, height - 34, 0xFF5555);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
