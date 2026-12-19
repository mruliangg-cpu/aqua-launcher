package dev.aqua.client.module.impl;

import dev.aqua.client.compat.V;
import dev.aqua.client.compat.WorldCtx;
import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.setting.BoolSetting;
import dev.aqua.client.setting.ColorSetting;
import dev.aqua.client.setting.NumberSetting;
import dev.aqua.client.util.ColorUtil;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Pearl Trajectory — показывает траекторию и точку приземления ТВОЕГО эндерперла.
 * Физика симулируется один-в-один как у ванильного эндерперла (скорость 1.5, гравитация 0.03,
 * сопротивление 0.99, наследование скорости игрока), так что маркер совпадает с реальным местом.
 */
public class PearlTrajectory extends Module {
    private final BoolSetting onlyHolding = add(new BoolSetting("Только с перлом в руке", true));
    private final ColorSetting lineColor = add(new ColorSetting("Цвет траектории", 0xFF3EE6FF));
    private final NumberSetting width = add(new NumberSetting("Толщина линии", 2, 1, 5, 0.5, "px"));
    private final BoolSetting landBox = add(new BoolSetting("Окошко приземления", true));
    private final ColorSetting boxColor = add(new ColorSetting("Цвет окошка", 0x803EE6FF));
    private final NumberSetting boxSize = add(new NumberSetting("Размер окошка", 0.6, 0.2, 1.0, 0.1, ""), landBox::isOn);
    private final BoolSetting beam = add(new BoolSetting("Луч вверх", true), landBox::isOn);

    public PearlTrajectory() {
        super("Pearl Trajectory", "Траектория и точка приземления твоего эндерперла", Category.RENDER);
    }

    private boolean holdingPearl(PlayerEntity p) {
        return p.getMainHandStack().isOf(Items.ENDER_PEARL) || p.getOffHandStack().isOf(Items.ENDER_PEARL);
    }

    public void render(WorldCtx ctx) {
        if (!isEnabled() || mc.player == null || mc.world == null) return;
        PlayerEntity p = mc.player;
        if (onlyHolding.isOn() && !holdingPearl(p)) return;

        // --- Симуляция эндерперла ---
        Vec3d pos = new Vec3d(p.getX(), p.getEyeY() - 0.1, p.getZ());
        float pitch = p.getPitch(ctx.tickDelta());
        float yaw = p.getYaw(ctx.tickDelta());
        double rp = Math.toRadians(pitch), ry = Math.toRadians(yaw);
        Vec3d dir = new Vec3d(-Math.sin(ry) * Math.cos(rp), -Math.sin(rp), Math.cos(ry) * Math.cos(rp)).normalize();
        Vec3d vel = dir.multiply(1.5);
        Vec3d pv = p.getVelocity();
        vel = vel.add(pv.x, p.isOnGround() ? 0 : pv.y, pv.z); // перл наследует скорость игрока

        final double gravity = 0.03, drag = 0.99;
        List<Vec3d> path = new ArrayList<>();
        path.add(pos);
        Vec3d landing = null;
        for (int i = 0; i < 400; i++) {
            Vec3d next = pos.add(vel);
            BlockHitResult hit = mc.world.raycast(new RaycastContext(pos, next,
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK) {
                path.add(hit.getPos());
                landing = hit.getPos();
                break;
            }
            pos = next;
            path.add(pos);
            vel = vel.multiply(drag);
            vel = new Vec3d(vel.x, vel.y - gravity, vel.z);
            if (pos.y < mc.world.getBottomY() - 8) break;
        }
        if (path.size() < 2) return;

        // --- Отрисовка ---
        MatrixStack ms = ctx.matrices();
        if (ms == null || ctx.consumers() == null) return;
        Vec3d cam = V.camPos(ctx.camera());
        int lc = lineColor.color();
        float r = ColorUtil.red(lc) / 255f, g = ColorUtil.green(lc) / 255f, b = ColorUtil.blue(lc) / 255f, a = ColorUtil.alpha(lc) / 255f;
        float w = width.getFloat();
        VertexConsumer lines = ctx.consumers().getBuffer(V.lines());
        MatrixStack.Entry entry = ms.peek();
        for (int i = 1; i < path.size(); i++) {
            Vec3d p1 = path.get(i - 1).subtract(cam), p2 = path.get(i).subtract(cam);
            float dx = (float) (p2.x - p1.x), dy = (float) (p2.y - p1.y), dz = (float) (p2.z - p1.z);
            float len = MathHelper.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6f) continue;
            dx /= len; dy /= len; dz /= len;
            V.end(V.normal(V.lineWidth(lines.vertex(entry.getPositionMatrix(), (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, a), w), entry, dx, dy, dz));
            V.end(V.normal(V.lineWidth(lines.vertex(entry.getPositionMatrix(), (float) p2.x, (float) p2.y, (float) p2.z).color(r, g, b, a), w), entry, dx, dy, dz));
        }

        // --- Окошко приземления ---
        if (landing != null && landBox.isOn()) {
            double s = boxSize.get() / 2.0;
            Box box = new Box(landing.x - s, landing.y - s, landing.z - s, landing.x + s, landing.y + s, landing.z + s);
            int bc = boxColor.color();
            float br = ColorUtil.red(bc) / 255f, bg = ColorUtil.green(bc) / 255f, bb = ColorUtil.blue(bc) / 255f, ba = ColorUtil.alpha(bc) / 255f;
            drawBoxEdges(ms, lines, entry, box, cam, br, bg, bb, ba, w);
            if (beam.isOn()) dev.aqua.client.util.WorldText.beam(ctx, landing, (0xFF << 24) | (lc & 0xFFFFFF), 64);
        }
        dev.aqua.client.util.WorldText.flush(ctx);
    }

    private void drawBoxEdges(MatrixStack ms, VertexConsumer lines, MatrixStack.Entry entry, Box box, Vec3d cam,
                              float r, float g, float b, float a, float w) {
        double x1 = box.minX - cam.x, y1 = box.minY - cam.y, z1 = box.minZ - cam.z;
        double x2 = box.maxX - cam.x, y2 = box.maxY - cam.y, z2 = box.maxZ - cam.z;
        double[][] e = {
                {x1, y1, z1, x2, y1, z1}, {x2, y1, z1, x2, y1, z2}, {x2, y1, z2, x1, y1, z2}, {x1, y1, z2, x1, y1, z1},
                {x1, y2, z1, x2, y2, z1}, {x2, y2, z1, x2, y2, z2}, {x2, y2, z2, x1, y2, z2}, {x1, y2, z2, x1, y2, z1},
                {x1, y1, z1, x1, y2, z1}, {x2, y1, z1, x2, y2, z1}, {x2, y1, z2, x2, y2, z2}, {x1, y1, z2, x1, y2, z2},
        };
        for (double[] s : e) {
            float dx = (float) (s[3] - s[0]), dy = (float) (s[4] - s[1]), dz = (float) (s[5] - s[2]);
            float len = MathHelper.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6f) continue;
            dx /= len; dy /= len; dz /= len;
            V.end(V.normal(V.lineWidth(lines.vertex(entry.getPositionMatrix(), (float) s[0], (float) s[1], (float) s[2]).color(r, g, b, a), w), entry, dx, dy, dz));
            V.end(V.normal(V.lineWidth(lines.vertex(entry.getPositionMatrix(), (float) s[3], (float) s[4], (float) s[5]).color(r, g, b, a), w), entry, dx, dy, dz));
        }
    }
}
