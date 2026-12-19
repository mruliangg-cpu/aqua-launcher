package dev.aqua.client.module.impl;

import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.setting.BoolSetting;
import dev.aqua.client.setting.ButtonSetting;
import dev.aqua.client.setting.ModeSetting;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GraphicsMode;
import net.minecraft.client.option.SimpleOption;
//#if MC >= 1.21.2
import net.minecraft.particle.ParticlesMode;
//#else
import net.minecraft.client.option.ParticlesMode;
//#endif
import net.minecraft.text.Text;

import java.util.Locale;

/**
 * Auto Settings — определяет твоё железо (ядра, ОЗУ, видеокарту) и подбирает графику под него:
 * ползунок приоритета от «Максимум FPS» до «Максимум красоты». Настраивает ванильные параметры,
 * которые и используют установленные FPS-моды (Sodium и т.п.).
 */
public class AutoSettings extends Module {
    private final ModeSetting priority = add(new ModeSetting("Приоритет", "Баланс", "Максимум FPS", "Баланс", "Максимум красоты"));
    private final BoolSetting onJoin = add(new BoolSetting("Применять при входе в мир", false));

    private boolean applied;

    public AutoSettings() {
        super("Auto Settings", "Подбирает графику под твоё железо: максимум FPS ↔ максимум красоты", Category.PERFORMANCE);
        add(new ButtonSetting("Показать железо", "Показать", this::printHw));
        add(new ButtonSetting("Настроить под меня", "Применить", this::apply));
    }

    private int cores() { return Runtime.getRuntime().availableProcessors(); }
    private long ramMB() { return Runtime.getRuntime().maxMemory() / 1048576L; }

    private int tier() {
        int c = cores();
        long ram = ramMB();
        int score = 0;
        if (c >= 8) score += 2; else if (c >= 4) score += 1;
        if (ram >= 6000) score += 2; else if (ram >= 3000) score += 1;
        if (score >= 4) return 2;
        if (score >= 2) return 1;
        return 0;
    }

    private void printHw() {
        if (mc.player == null) return;
        mc.player.sendMessage(Text.literal("§5[Aqua] §fЖелезо: §d" + cores() + "§f ядер CPU, §d" + ramMB() + "§fМБ ОЗУ выделено игре"), false);
        mc.player.sendMessage(Text.literal("§5[Aqua] §fУровень железа: §d" + tier() + "§f/2 · приоритет: §d" + priority.get()), false);
    }

    public void apply() {
        int q = tier() + 1; // 1..3 базово
        if (priority.is("Максимум FPS")) q -= 2;
        else if (priority.is("Максимум красоты")) q += 1;
        if (q < 0) q = 0;
        if (q > 4) q = 4;
        preset(q);
        if (mc.player != null)
            mc.player.sendMessage(Text.literal("§5[Aqua] §fНастроено под твоё железо — уровень качества §d" + q + "§f/4. Если не применилось сразу — перезайди в мир."), false);
    }

    private void preset(int q) {
        var o = mc.options;
        int[] view = {5, 7, 10, 14, 20};
        double[] dist = {0.5, 0.75, 1.0, 1.0, 1.0};
        int[] blend = {0, 1, 2, 3, 5};
        set(o.getViewDistance(), view[q]);
        set(o.getEntityDistanceScaling(), dist[q]);
        set(o.getBiomeBlendRadius(), blend[q]);
        set(o.getCloudRenderMode(), q <= 1 ? CloudRenderMode.OFF : q == 2 ? CloudRenderMode.FAST : CloudRenderMode.FANCY);
        set(o.getEntityShadows(), q >= 2);
        set(o.getAo(), q >= 2);
        set(o.getParticles(), q == 0 ? ParticlesMode.MINIMAL : q <= 2 ? ParticlesMode.DECREASED : ParticlesMode.ALL);
        set(o.getMaxFps(), q <= 1 ? 260 : 120);
        set(o.getEnableVsync(), q >= 3);
        //#if MC < 1.21.11
        set(o.getGraphicsMode(), q <= 1 ? GraphicsMode.FAST : GraphicsMode.FANCY);
        //#endif
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void set(SimpleOption option, Object value) {
        if (value != null && !value.equals(option.getValue())) option.setValue(value);
    }

    @Override
    public void onTick() {
        if (onJoin.isOn() && !applied && mc.player != null) {
            applied = true;
            apply();
        }
    }
}
