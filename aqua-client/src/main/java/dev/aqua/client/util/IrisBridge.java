package dev.aqua.client.util;

import net.fabricmc.loader.api.FabricLoader;

/** Мостик к Iris через рефлексию — чтобы клиент компилировался без Iris в classpath. */
public final class IrisBridge {
    private IrisBridge() {}

    public static boolean available() {
        FabricLoader fl = FabricLoader.getInstance();
        return fl.isModLoaded("iris") || fl.isModLoaded("oculus");
    }

    private static Class<?> apiClass() throws ClassNotFoundException {
        try { return Class.forName("net.irisshaders.iris.api.v0.IrisApi"); }
        catch (ClassNotFoundException e) { return Class.forName("net.coderbot.iris.api.v0.IrisApi"); }
    }

    /** Включить/выключить шейдеры и применить сразу. */
    public static void setEnabled(boolean on) {
        try {
            Class<?> api = apiClass();
            Object inst = api.getMethod("getInstance").invoke(null);
            Object cfg = api.getMethod("getConfig").invoke(inst);
            cfg.getClass().getMethod("setShadersEnabledAndApply", boolean.class).invoke(cfg, on);
        } catch (Throwable ignored) {}
    }

    public static boolean enabled() {
        try {
            Class<?> api = apiClass();
            Object inst = api.getMethod("getInstance").invoke(null);
            Object r = api.getMethod("getConfig").invoke(inst);
            return (boolean) r.getClass().getMethod("areShadersEnabled").invoke(r);
        } catch (Throwable e) { return false; }
    }
}
