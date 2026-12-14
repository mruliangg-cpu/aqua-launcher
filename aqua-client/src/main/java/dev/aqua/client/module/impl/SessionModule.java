package dev.aqua.client.module.impl;
//#if MC >= 1.21.11
import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.setting.ButtonSetting;
import dev.ulian.aquasession.session.SessionManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

/** Общая сессия (Aqua Session): дай адрес — друг заходит с обычного Minecraft, смотрит твоими глазами и может взять управление. Меню — кнопка ниже или .session в чате. */
public class SessionModule extends Module {
    public SessionModule() {
        super("Session", "Общая сессия: друг заходит по адресу, смотрит твоими глазами и может взять управление. Меню — кнопка или .session", Category.MISC);
        add(new ButtonSetting("Меню сессии", "Открыть", () -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            mc.setScreen(new dev.ulian.aquasession.gui.SessionScreen(mc.currentScreen));
        }));
        add(new ButtonSetting("Старт/стоп сессии", "Переключить", () -> {
            SessionManager s = SessionManager.get();
            if (s.isRunning()) s.stop(Text.literal("Сессия остановлена."));
            else s.start();
        }));
    }
}
//#endif
