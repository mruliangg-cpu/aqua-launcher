package dev.aqua.client.module.impl;

import dev.aqua.client.gui.Render2D;
import dev.aqua.client.module.Category;
import dev.aqua.client.module.HudModule;
import dev.aqua.client.setting.BoolSetting;
import dev.aqua.client.setting.ColorSetting;
import dev.aqua.client.setting.NumberSetting;
import dev.aqua.client.util.ColorUtil;
import dev.aqua.client.util.Lang;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Pearl Cam — отдельное окошко (двигается и масштабируется в HUD-редакторе), которое в реальном
 * времени показывает полёт эндерперла с точки зрения самого перла: видно траекторию, точку падения
 * и землю, к которой он летит. Если ты реально кинул перл — камера следует за живым перлом;
 * иначе проигрывается симуляция броска по твоему прицелу.
 * Рендер — собственная проекция 3D→2D внутри окна (без второй камеры мира), поэтому работает на всех версиях.
 */
public class PearlCam extends HudModule {
    private final BoolSetting onlyHolding = add(new BoolSetting("Только с перлом в руке", true));
    private final BoolSetting followReal = add(new BoolSetting("Следить за реальным перлом", true));
    private final NumberSetting flightTime = add(new NumberSetting("Длина проигрывания", 2.2, 1.0, 6.0, 0.1, "с"));
    private final NumberSetting fov = add(new NumberSetting("Угол обзора", 75, 40, 110, 5, "°"));
    private final BoolSetting grid = add(new BoolSetting("Сетка земли", true));
    private final ColorSetting trajColor = add(new ColorSetting("Цвет траектории", 0xFF3EE6FF));
    private final ColorSetting landColor = add(new ColorSetting("Цвет точки падения", 0xFFFF5B5B));

    private float t;            // прогресс симуляции 0..1
    private long lastNs = System.nanoTime();

    public PearlCam() {
        super("Pearl Cam", "Окошко с полётом эндерперла от его лица: траектория и точка падения", Category.HUD, 0.012f, 0.30f);
        this.width = 116;
        this.height = 86;
    }

    private boolean holding(PlayerEntity p) {
        return p.getMainHandStack().isOf(Items.ENDER_PEARL) || p.getOffHandStack().isOf(Items.ENDER_PEARL);
    }

    /** Симуляция полёта эндерперла из точки pos со скоростью vel. Возвращает список точек пути. */
    private List<Vec3d> simulate(Vec3d pos, Vec3d vel, PlayerEntity p) {
        final double gravity = 0.03, drag = 0.99;
        List<Vec3d> path = new ArrayList<>();
        path.add(pos);
        for (int i = 0; i < 500; i++) {
            Vec3d next = pos.add(vel);
            BlockHitResult hit = mc.world.raycast(new RaycastContext(pos, next,
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK) { path.add(hit.getPos()); break; }
            pos = next;
            path.add(pos);
            vel = vel.multiply(drag);
            vel = new Vec3d(vel.x, vel.y - gravity, vel.z);
            if (pos.y < mc.world.getBottomY() - 8) break;
        }
        return path;
    }

    private EnderPearlEntity realPearl() {
        try {
            PlayerEntity p = mc.player;
            Box area = p.getBoundingBox().expand(80);
            EnderPearlEntity best = null;
            double bd = Double.MAX_VALUE;
            for (EnderPearlEntity e : mc.world.getEntitiesByClass(EnderPearlEntity.class, area, e -> true)) {
                double d = e.squaredDistanceTo(p);
                if (d < bd) { bd = d; best = e; }
            }
            return best;
        } catch (Throwable ignored) { return null; }
    }

    @Override
    protected void draw(DrawContext ctx, boolean editor) {
        int w = width, h = height;
        // рамка окна
        Render2D.roundRect(ctx, 0, 0, w, h, 4, 0xE6071826);
        Render2D.roundOutline(ctx, 0, 0, w, h, 4, 0xFF123A54);
        Render2D.rect(ctx, 0, 0, w, 12, 0xFF0E2E45);
        text(ctx, "Pearl Cam", 4, 3, 0xFF8FE6FF);

        int viewTop = 13, viewH = h - 13;
        float cx = w / 2f, cy = viewTop + viewH / 2f;

        PlayerEntity p = mc.player;
        boolean live = false;
        Vec3d camPos, camVel;
        List<Vec3d> path;

        EnderPearlEntity rp = followReal.isOn() && p != null && mc.world != null ? realPearl() : null;
        if (rp != null) {
            // живой перл: камера летит с ним, траектория считается от его позиции
            live = true;
            camPos = new Vec3d(rp.getX(), rp.getY(), rp.getZ());
            camVel = rp.getVelocity();
            path = simulate(camPos, camVel.lengthSquared() < 1e-6 ? new Vec3d(0, -0.1, 0) : camVel, p);
        } else {
            if (p == null || mc.world == null || (onlyHolding.isOn() && !holding(p))) {
                centered(ctx, Lang.t("возьми перл", "hold a pearl"), cx, cy - 4, 0x807FB2C8);
                return;
            }
            // симуляция броска по прицелу
            Vec3d start = new Vec3d(p.getX(), p.getEyeY() - 0.1, p.getZ());
            float pitch = p.getPitch(), yaw = p.getYaw();
            double rpi = Math.toRadians(pitch), ryw = Math.toRadians(yaw);
            Vec3d dir = new Vec3d(-Math.sin(ryw) * Math.cos(rpi), -Math.sin(rpi), Math.cos(ryw) * Math.cos(rpi)).normalize();
            Vec3d vel = dir.multiply(1.5);
            Vec3d pv = p.getVelocity();
            vel = vel.add(pv.x, p.isOnGround() ? 0 : pv.y, pv.z);
            List<Vec3d> full = simulate(start, vel, p);
            if (full.size() < 2) { centered(ctx, Lang.t("нет цели", "no target"), cx, cy - 4, 0x807FB2C8); return; }
            // прогресс по времени
            long now = System.nanoTime();
            float dt = (float) ((now - lastNs) / 1e9);
            lastNs = now;
            t += dt / Math.max(0.5f, flightTime.getFloat());
            if (t >= 1f) t -= 1f;
            int idx = Math.min(full.size() - 2, (int) (t * (full.size() - 1)));
            camPos = full.get(idx);
            camVel = full.get(idx + 1).subtract(full.get(idx));
            path = new ArrayList<>(full.subList(idx, full.size()));
        }

        Vec3d landing = path.isEmpty() ? null : path.get(path.size() - 1);

        // базис камеры
        Vec3d fwd = camVel.lengthSquared() < 1e-6 ? new Vec3d(0, 0, 1) : camVel.normalize();
        Vec3d up0 = Math.abs(fwd.y) > 0.98 ? new Vec3d(0, 0, 1) : new Vec3d(0, 1, 0);
        Vec3d right = fwd.crossProduct(up0).normalize();
        Vec3d up = right.crossProduct(fwd).normalize();
        float focal = (float) (viewH / 2f / Math.tan(Math.toRadians(fov.get()) / 2.0));

        // сетка земли вокруг точки падения
        if (grid.isOn() && landing != null) {
            int gc = 0x4466C8E6;
            int bx = (int) Math.floor(landing.x), bz = (int) Math.floor(landing.z);
            double gy = Math.floor(landing.y);
            for (int gx = -5; gx <= 5; gx++) {
                drawWorldLine(ctx, new Vec3d(bx + gx, gy, bz - 5), new Vec3d(bx + gx, gy, bz + 5),
                        camPos, right, up, fwd, focal, cx, cy, w, viewTop, viewH, gc);
            }
            for (int gz = -5; gz <= 5; gz++) {
                drawWorldLine(ctx, new Vec3d(bx - 5, gy, bz + gz), new Vec3d(bx + 5, gy, bz + gz),
                        camPos, right, up, fwd, focal, cx, cy, w, viewTop, viewH, gc);
            }
        }

        // траектория впереди
        int tc = trajColor.color();
        float[] prev = null;
        for (int i = 0; i < path.size(); i++) {
            float[] s = project(path.get(i), camPos, right, up, fwd, focal, cx, cy);
            if (s != null && prev != null) segment(ctx, prev[0], prev[1], s[0], s[1], w, viewTop, viewH, tc);
            prev = s;
        }

        // точка падения
        if (landing != null) {
            float[] s = project(landing, camPos, right, up, fwd, focal, cx, cy);
            if (s != null && inView(s[0], s[1], w, viewTop, viewH)) {
                int lc = landColor.color();
                Render2D.circle(ctx, s[0], s[1], 3.2f, lc);
                Render2D.circle(ctx, s[0], s[1], 1.4f, 0xFFFFFFFF);
                double dist = Math.sqrt(camPos.squaredDistanceTo(landing));
                centered(ctx, (int) Math.round(dist) + Lang.t(" бл", " m"), s[0], s[1] + 4, lc);
            }
        }

        // сам перл — мы «едем» на нём, рисуем его у низа окна
        Render2D.circle(ctx, cx, viewTop + viewH - 10, 4.5f, 0xFF7CF2D4);
        Render2D.circle(ctx, cx - 1.2f, viewTop + viewH - 11.5f, 1.6f, 0xFFECFFFB);

        if (live) text(ctx, "● LIVE", w - 34, 3, 0xFFFF5B5B);
    }

    /** Проекция мировой точки в координаты окна. null — если позади камеры. */
    private float[] project(Vec3d pw, Vec3d cam, Vec3d right, Vec3d up, Vec3d fwd, float focal, float cx, float cy) {
        Vec3d rel = pw.subtract(cam);
        double depth = rel.dotProduct(fwd);
        if (depth < 0.05) return null;
        double hx = rel.dotProduct(right);
        double vy = rel.dotProduct(up);
        return new float[]{(float) (cx + hx / depth * focal), (float) (cy - vy / depth * focal)};
    }

    private void drawWorldLine(DrawContext ctx, Vec3d a, Vec3d b, Vec3d cam, Vec3d right, Vec3d up, Vec3d fwd,
                               float focal, float cx, float cy, int w, int vt, int vh, int color) {
        float[] pa = project(a, cam, right, up, fwd, focal, cx, cy);
        float[] pb = project(b, cam, right, up, fwd, focal, cx, cy);
        if (pa != null && pb != null) segment(ctx, pa[0], pa[1], pb[0], pb[1], w, vt, vh, color);
    }

    private boolean inView(float x, float y, int w, int vt, int vh) {
        return x >= 0 && x <= w && y >= vt && y <= vt + vh;
    }

    /** Отрезок точками (внутри области окна). */
    private void segment(DrawContext ctx, float x1, float y1, float x2, float y2, int w, int vt, int vh, int color) {
        float dx = x2 - x1, dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.01f) return;
        int steps = Math.min(120, (int) (len / 1.6f) + 1);
        for (int i = 0; i <= steps; i++) {
            float x = x1 + dx * i / steps, y = y1 + dy * i / steps;
            if (inView(x, y, w, vt, vh)) Render2D.circle(ctx, x, y, 1.1f, color);
        }
    }

    private void centered(DrawContext ctx, String s, float cx, float y, int color) {
        text(ctx, s, (int) (cx - Render2D.width(s) / 2f), (int) y, color);
    }
}
