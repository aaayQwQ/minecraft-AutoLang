package com.aaayq.autolang;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.function.Consumer;
import java.util.logging.Logger;

/** Fabric client entry point for AutoLang. */
public final class AutoLangClient implements ClientModInitializer {
    public static final Logger LOGGER = Logger.getLogger("AutoLang");
    public static final AutoLangConfig CONFIG = new AutoLangConfig();

    private static Translator translator;
    private static KeyBinding openConfigKey;

    @Override
    public void onInitializeClient() {
        CONFIG.load();
        translator = new Translator(CONFIG);

        openConfigKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autolang.open_config",
                InputUtil.Type.KEYSYM,
                75,
                "category.autolang"));

        ClientTickEvents.END_CLIENT_TICK.register(new ClientTickEvents.EndTick() {
            private int configCheckTicks;

            @Override
            public void onEndTick(MinecraftClient client) {
                if (++configCheckTicks >= 20) {
                    configCheckTicks = 0;
                    CONFIG.reloadIfChanged();
                }
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openConfigKey.wasPressed()) {
                CONFIG.load();
                client.setScreen(new AutoLangConfigScreen(client.currentScreen));
            }
        });

        ClientReceiveMessageEvents.CHAT.register(
                (message, signedMessage, sender, parameters, receivedAt) -> {
                    MinecraftClient client = MinecraftClient.getInstance();
                    AutoLangConfig.Settings settings = CONFIG.snapshot();
                    if (!settings.translatePlayerMessages || client.player == null) return;

                    String senderName = sender == null || sender.getName() == null
                            ? "Player" : sender.getName();
                    if (sender != null && senderName.equalsIgnoreCase(
                            client.getSession().getUsername())) {
                        return;
                    }
                    translator.translate(message.getString(), senderName);
                });

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            AutoLangConfig.Settings settings = CONFIG.snapshot();
            if (!settings.translateServerMessages || client.player == null) return;
            translator.translate(message.getString(), "Server");
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            Translator current = translator;
            if (current != null) {
                current.close();
                translator = null;
            }
        });

        LOGGER.info("AutoLang initialized. Config: "
                + CONFIG.getConfigPath() + ". Press K to open settings.");
    }

    static void testApi(Consumer<String> completion) {
        Translator current = translator;
        if (current == null) {
            completion.accept("翻译客户端尚未初始化。");
            return;
        }
        current.testConnection(completion);
    }

    static void showTranslation(String sender, String translated) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.inGameHud != null && client.player != null) {
                Text line = Text.literal(
                        "[AutoLang] " + sender + ": " + translated)
                        .formatted(Formatting.GRAY);
                client.inGameHud.getChatHud().addMessage(line);
            }
        });
    }

    static void showStatus(String message, Formatting color) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.inGameHud != null && client.player != null) {
                client.inGameHud.getChatHud().addMessage(
                        Text.literal("[AutoLang] " + message).formatted(color));
            }
        });
    }
}
