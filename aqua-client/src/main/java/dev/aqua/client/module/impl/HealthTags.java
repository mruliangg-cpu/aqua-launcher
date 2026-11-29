package dev.aqua.client.module.impl;

import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.setting.BoolSetting;
import dev.aqua.client.setting.ColorSetting;
import dev.aqua.client.setting.ModeSetting;
import dev.aqua.client.setting.NumberSetting;
import dev.aqua.client.util.ColorUtil;
import dev.aqua.client.util.WorldText;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

/** Индикатор здоровья: сердечки/число HP над игроками и мобами. */
public class HealthTags extends Module {
    private final ModeSetting mode = add(new ModeSetting("Вид", "Сердце + число", "Сердце + число", "Только число", "Сердечки"));
    private final BoolSetting byHealth = add(new BoolSetting("Цвет по здоровью", true));
    private final ColorSetting color = add(new ColorSetting("Цвет", 0xFF3EE6FF)); // свой цвет (RGB/радуга), если «Цвет по здоровью» выключен
    private final BoolSetting walls = add(new BoolSetting("Через стены", false));
    private final BoolSetting players = add(new BoolSetting("Игроки", true));
    private final BoolSetting mobs = add(new BoolSetting("Мобы", true));
    private final NumberSetting range = add(new NumberSetting("Дистанция", 48, 8, 128, 1, "м"));

    public HealthTags() { super("Health Tags", "Сердца и HP над игроками и мобами", Category.RENDER); }

    public void render(dev.aqua.client.compat.WorldCtx ctx) {
        if (!isEnabled() || mc.world == null || mc.player == null) return;
        double max = range.getFloat();
        boolean any = false;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || e == mc.player) continue;
            if (e instanceof ArmorStandEntity || e.isInvisible()) continue;
            boolean isPlayer = e instanceof PlayerEntity;
            if (isPlayer ? !players.isOn() : !mobs.isOn()) continue;
            float hp = le.getHealth();
            float mx = le.getMaxHealth();
            if (mx <= 0) continue;
            if (e.squaredDistanceTo(mc.player) > max * max) continue;

            float frac = Math.max(0, Math.min(1, hp / mx));
            int col = byHealth.isOn() ? ColorUtil.lerp(0xFFFF3B3B, 0xFF5CFF7A, frac) : color.color();
            int shown = (int) Math.ceil(hp);
            String text;
            if (mode.is("Только число")) text = shown + "";
            else if (mode.is("Сердечки")) {
                int hearts = (int) Math.ceil(hp / 2f);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(hearts, 20); i++) sb.append('❤');
                text = sb.toString();
            } else text = "❤ " + shown;

            Vec3d p = e.getLerpedPos(ctx.tickDelta()).add(0, e.getHeight() + (isPlayer ? 0.85 : 0.55), 0);
            WorldText.label(ctx, p, text, col, 1.0f, walls.isOn());
            any = true;
        }
        if (any) WorldText.flush(ctx);
    }
}
