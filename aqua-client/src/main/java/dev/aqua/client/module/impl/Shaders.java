package dev.aqua.client.module.impl;

import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.util.IrisBridge;

/** Включает/выключает шейдеры Iris (встроенный DreamLight) прямо в игре. */
public class Shaders extends Module {
    private boolean applied;

    public Shaders() { super("Shaders", "Шейдеры Iris (DreamLight) — вкл/выкл. Для PvP лучше выключать.", Category.CONTENT); }

    @Override
    protected void onEnable() { applied = false; } // применим на следующем тике, когда Iris готов

    @Override
    protected void onDisable() { applied = false; IrisBridge.setEnabled(false); }

    @Override
    public void onTick() {
        if (!applied && isEnabled()) { IrisBridge.setEnabled(true); applied = true; }
    }
}
