package dev.aqua.client.module.impl;

import dev.aqua.client.gui.Render2D;
import dev.aqua.client.module.Category;
import dev.aqua.client.module.HudModule;
import dev.aqua.client.render.PearlCamRender;
import dev.aqua.client.setting.BoolSetting;
import dev.aqua.client.setting.NumberSetting;
import dev.aqua.client.util.Lang;
import net.minecraft.client.gui.DrawContext;

/**
 * Pearl Cam — отдельное окошко (двигается и масштабируется в HUD-редакторе), в котором НАСТОЯЩИЙ мир
 * рендерится второй камерой с точки эндерперла. Сам мир рисует второй проход (PearlCamRender + миксины);
 * этот модуль рисует рамку окна и подсказку.
 */
public class PearlCam extends HudModule {
    public static PearlCam INSTANCE;

    private final BoolSetting onlyHolding = add(new BoolSetting("Только с перлом в руке", true));
    private final BoolSetting followReal = add(new BoolSetting("Следить за реальным перлом", true));
    private final NumberSetting flightTime = add(new NumberSetting("Длина проигрывания", 2.2, 1.0, 6.0, 0.1, "с"));

    public PearlCam() {
        super("Pearl Cam", "Окошко с настоящим миром из точки эндерперла (куда он летит)", Category.HUD, 0.012f, 0.30f);
        this.width = 140;
        this.height = 100;
        INSTANCE = this;
    }

    public boolean onlyHolding() { return onlyHolding.isOn(); }
    public boolean followReal() { return followReal.isOn(); }
    public float flightTime() { return flightTime.getFloat(); }

    @Override
    protected void draw(DrawContext ctx, boolean editor) {
        int w = width, h = height;
        Render2D.rect(ctx, 0, 0, w, 13, 0xFF0E2E45);
        text(ctx, "Pearl Cam", 4, 3, 0xFF8FE6FF);
        if (PearlCamRender.live) text(ctx, "● LIVE", w - 34, 3, 0xFFFF5B5B);

        boolean shown = PearlCamRender.shown;
        PearlCamRender.shown = false;
        if (!shown) {
            Render2D.rect(ctx, 0, 13, w, h - 13, 0xE6071826);
            String s = Lang.t("возьми / кинь перл", "hold or throw a pearl");
            text(ctx, s, (int) (w / 2f - Render2D.width(s) / 2f), h / 2 + 2, 0x807FB2C8);
        }
        Render2D.roundOutline(ctx, 0, 0, w, h, 2, 0xFF123A54);
    }
}
