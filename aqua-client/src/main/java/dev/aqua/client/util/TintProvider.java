//#if MC >= 1.21.9
package dev.aqua.client.util;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;

/** Оборачивает провайдер вершин, подкрашивая геометрию предмета выбранным цветом (свечение в руке, 1.21.9+). */
public class TintProvider implements VertexConsumerProvider {
    private final VertexConsumerProvider delegate;
    private final int tr, tg, tb;

    public TintProvider(VertexConsumerProvider delegate, int tr, int tg, int tb) {
        this.delegate = delegate; this.tr = tr; this.tg = tg; this.tb = tb;
    }

    @Override
    public VertexConsumer getBuffer(RenderLayer layer) {
        return new TintVC(delegate.getBuffer(layer), tr, tg, tb);
    }
}

class TintVC implements VertexConsumer {
    private final VertexConsumer d;
    private final int tr, tg, tb;

    TintVC(VertexConsumer d, int tr, int tg, int tb) { this.d = d; this.tr = tr; this.tg = tg; this.tb = tb; }

    @Override public VertexConsumer vertex(float x, float y, float z) { d.vertex(x, y, z); return this; }
    @Override public VertexConsumer color(int r, int g, int b, int a) { d.color(r * tr / 255, g * tg / 255, b * tb / 255, a); return this; }
    @Override public VertexConsumer texture(float u, float v) { d.texture(u, v); return this; }
    @Override public VertexConsumer overlay(int u, int v) { d.overlay(u, v); return this; }
    @Override public VertexConsumer light(int u, int v) { d.light(u, v); return this; }
    @Override public VertexConsumer normal(float x, float y, float z) { d.normal(x, y, z); return this; }
    //#if MC >= 1.21.11
    @Override public VertexConsumer lineWidth(float width) { d.lineWidth(width); return this; }
    @Override public VertexConsumer color(int argb) {
        int a = (argb >>> 24) & 0xFF, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        d.color(r * tr / 255, g * tg / 255, b * tb / 255, a); return this;
    }
    //#endif
}
//#endif
