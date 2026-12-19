package dev.aqua.client.module.impl;

import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.setting.ModeSetting;
import dev.aqua.client.setting.NumberSetting;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;

import java.util.Random;

/** Красивые атмосферные частицы вокруг игрока — делают мир живее. Дёшево по FPS. */
public class Visuals extends Module {
    private final ModeSetting type = add(new ModeSetting("Частицы", "Звёздочки", "Звёздочки", "Чары", "Портал", "Искры", "Души"));
    private final NumberSetting density = add(new NumberSetting("Плотность", 5, 1, 30, 1, "/тик"));
    private final NumberSetting radius = add(new NumberSetting("Радиус", 10, 3, 24, 1, "бл"));

    private final Random rnd = new Random();

    public Visuals() {
        super("Visuals", "Красивые атмосферные частицы вокруг тебя", Category.RENDER);
    }

    private ParticleEffect particle() {
        if (type.is("Чары")) return ParticleTypes.ENCHANT;
        if (type.is("Портал")) return ParticleTypes.PORTAL;
        if (type.is("Искры")) return ParticleTypes.ELECTRIC_SPARK;
        if (type.is("Души")) return ParticleTypes.SOUL_FIRE_FLAME;
        return ParticleTypes.END_ROD;
    }

    @Override
    public void onTick() {
        if (mc.player == null || mc.world == null) return;
        ParticleEffect p = particle();
        double r = radius.get();
        int n = density.get().intValue();
        for (int i = 0; i < n; i++) {
            double x = mc.player.getX() + (rnd.nextDouble() * 2 - 1) * r;
            double y = mc.player.getY() + rnd.nextDouble() * r * 0.8;
            double z = mc.player.getZ() + (rnd.nextDouble() * 2 - 1) * r;
            dev.aqua.client.compat.V.particle(p, x, y, z, 0.0, 0.01, 0.0);
        }
    }
}
