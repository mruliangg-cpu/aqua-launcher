package dev.aqua.client.module.impl;

import dev.aqua.client.compat.V;
import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.setting.BoolSetting;
import net.minecraft.resource.ResourcePackProfile;

import java.util.ArrayList;
import java.util.List;

/** Включение/выключение Аква-ресурс-паков прямо в игре (меню на правый Shift). Паки скачиваются лаунчером. */
public class ResourcePacksMenu extends Module {
    // Настройка -> ключевое слово в названии пака
    private final String[][] map = {
        { "Dramatic Skys",        "dramatic" },
        { "Faithful 32x",         "faithful 32" },
        { "Faithful 64x",         "faithful 64" },
        { "Clear Lava and Water", "clear lava" },
        { "Actually 3D",          "actually 3d" },
        { "Bare Bones",           "bare bones" },
    };
    private final BoolSetting[] toggles = new BoolSetting[map.length];
    private int ticks;

    public ResourcePacksMenu() {
        super("Resource Packs", "Включай ресурс-паки Aqua прямо в игре", Category.CONTENT);
        for (int i = 0; i < map.length; i++) toggles[i] = add(new BoolSetting(map[i][0], false));
    }

    @Override
    public void onTick() {
        if (mc == null || (++ticks % 20) != 0) return; // раз в секунду, не каждый тик
        List<ResourcePackProfile> all;
        try { all = V.packProfiles(); } catch (Exception e) { return; }
        List<String> enabled = new ArrayList<>(V.enabledPackIds());
        boolean changed = false;
        for (int i = 0; i < map.length; i++) {
            String kw = map[i][1];
            String id = null;
            for (ResourcePackProfile p : all) {
                String name = (V.packId(p) + " " + p.getDisplayName().getString()).toLowerCase();
                if (name.contains(kw)) { id = V.packId(p); break; }
            }
            if (id == null) continue; // пак ещё не скачан лаунчером
            boolean want = toggles[i].isOn();
            boolean has = enabled.contains(id);
            if (want && !has) { enabled.add(id); changed = true; }
            else if (!want && has) { enabled.remove(id); changed = true; }
        }
        if (changed) V.applyPacks(enabled);
    }
}
