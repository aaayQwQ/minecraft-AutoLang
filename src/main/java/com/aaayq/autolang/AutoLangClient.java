package com.aaayq.autolang;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.util.InputUtil;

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
        AutoLangHud.register();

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
            if (client.player == null) return;

            // Some servers relay unsigned player chat through the GAME event.
            // Match explicit sender labels against names currently in the tab list.
            ChatMessageClassifier.Match playerChat =
                    classifyGameMessage(message.getString(), client);
            if (playerChat != null) {
                if (settings.translatePlayerMessages
                        && !playerChat.sender.equalsIgnoreCase(client.getSession().getUsername())) {
                    translator.translate(playerChat.message, playerChat.sender);
                }
                return;
            }

            // Unmatched GAME messages are server/system messages.
            if (settings.translateServerMessages) {
                translator.translate(message.getString(), AutoLangHud.SERVER_SOURCE);
            }
        });

    private static ChatMessageClassifier.Match classifyGameMessage(
            String rawMessage, MinecraftClient client) {
        if (rawMessage == null || client.getNetworkHandler() == null) return null;

        java.util.List<String> knownNames = new java.util.ArrayList<String>();
        for (PlayerListEntry entry : client.getNetworkHandler().getPlayerList()) {
            if (entry.getProfile() != null) knownNames.add(entry.getProfile().getName());
            if (entry.getDisplayName() != null) knownNames.add(entry.getDisplayName().getString());
        }
        return ChatMessageClassifier.classify(rawMessage, knownNames);
    }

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
        AutoLangHud.addTranslation(sender, translated);
    }

    static void showStatus(String message, net.minecraft.util.Formatting color) {
        AutoLangHud.addStatus(message, color);
    }
}
