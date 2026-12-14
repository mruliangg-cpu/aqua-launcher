package dev.aqua.client.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/**
 * Мост к встроенному моду Aqua Bot (nested jar "aqua-builder").
 * Вкладка Codes в меню клиента открывает его меню рефлексией, чтобы Aqua Client
 * (Yarn) не зависел от кода бота (Mojang-маппинги) во время компиляции.
 */
public final class BotAccess {
    private BotAccess() {}

    public static final String BOT_MOD = "aqua-builder";
    public static final String BOT_SCREEN = "com.ulian.aquabuilder.gui.BotMenuScreen";

    /** Вводили ли код "bot" хоть раз (разблокирует горячую клавишу). Хранится в конфиге. */
    public static boolean everUnlocked = false;
    /** GLFW-код горячей клавиши меню бота (-1 = не назначена). Хранится в конфиге. */
    public static int key = -1;

    private static boolean wasDown = false;

    public static boolean botPresent() {
        try { return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(BOT_MOD); }
        catch (Throwable t) { return false; }
    }

    public static boolean isBotMenuOpen(MinecraftClient mc) {
        return mc.currentScreen != null && mc.currentScreen.getClass().getName().equals(BOT_SCREEN);
    }

    public static void openBotMenu(MinecraftClient mc) {
        try {
            Class<?> c = Class.forName(BOT_SCREEN);
            Screen s = (Screen) c.getDeclaredConstructor().newInstance();
            mc.setScreen(s);
        } catch (Throwable t) {
            if (mc.player != null) mc.player.sendMessage(Text.literal("§c[Aqua] Aqua Bot не найден в этой сборке."), false);
        }
    }

    /** Горячая клавиша меню бота (edge-detect); вызывается каждый клиентский тик. */
    public static void tick(MinecraftClient mc) {
        if (!everUnlocked || key <= 0) { wasDown = false; return; }
        boolean down;
        try { down = Keys.isKeyDown(key); } catch (Throwable t) { down = false; }
        if (down && !wasDown) {
            if (isBotMenuOpen(mc)) mc.setScreen(null);
            else if (mc.currentScreen == null) openBotMenu(mc);
        }
        wasDown = down;
    }
}
