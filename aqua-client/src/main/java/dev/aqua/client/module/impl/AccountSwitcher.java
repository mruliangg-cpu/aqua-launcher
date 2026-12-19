package dev.aqua.client.module.impl;

import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.setting.ButtonSetting;
import dev.aqua.client.setting.StringSetting;
import dev.aqua.client.util.Lang;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

/**
 * Смена аккаунта — вход под другим пиратским (offline) ником прямо в игре,
 * без сторонних модов. Вводишь ник, жмёшь «Сменить», затем перезаходишь на сервер.
 */
public class AccountSwitcher extends Module {
    private final StringSetting nick = add(new StringSetting("Ник", "", 16));

    public AccountSwitcher() {
        super("Смена аккаунта", "Войти под другим пиратским ником (offline)", Category.MISC);
        add(new ButtonSetting("Сменить аккаунт", "Сменить", this::doSwitch));
        add(new ButtonSetting("Показать текущий", "Показать", this::showCurrent));
    }

    private void doSwitch() {
        String n = nick.get() == null ? "" : nick.get().trim();
        if (n.length() < 3 || n.length() > 16) {
            msg(Lang.t("§cНик должен быть 3–16 символов", "§cNickname must be 3–16 chars"));
            return;
        }
        if (!n.matches("[A-Za-z0-9_]+")) {
            msg(Lang.t("§cТолько буквы, цифры и _", "§cOnly letters, digits and _"));
            return;
        }
        if (dev.aqua.client.compat.V.setOfflineSession(n)) {
            msg(Lang.t("§aАккаунт сменён на §b" + n + "§a. Перезайди на сервер.",
                       "§aSwitched to §b" + n + "§a. Reconnect to the server."));
        } else {
            msg(Lang.t("§cНе удалось сменить аккаунт", "§cFailed to switch account"));
        }
    }

    private void showCurrent() {
        String u = "?";
        try { u = MinecraftClient.getInstance().getSession().getUsername(); } catch (Throwable ignored) {}
        msg(Lang.t("§bТекущий аккаунт: §f" + u, "§bCurrent account: §f" + u));
    }

    private void msg(String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal(s), false);
        else dev.aqua.client.AquaClient.LOG.info("[AccountSwitcher] {}", s);
    }
}
