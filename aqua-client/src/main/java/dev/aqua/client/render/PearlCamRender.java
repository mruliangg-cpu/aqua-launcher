package dev.aqua.client.render;

import dev.aqua.client.module.impl.PearlCam;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.Window;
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
 * Состояние второго прохода рендера для Pearl Cam.
 * ACTIVE=true — мир рендерится во второй раз с точки эндерперла; CameraMixin переставляет камеру туда,
 * а GameRendererMixin обрезает проход scissor'ом в прямоугольник окошка.
 */
public final class PearlCamRender {
    private PearlCamRender() {}

    public static volatile boolean ACTIVE = false;
    public static boolean inPass = false;

    public static double camX, camY, camZ;
    public static float camYaw, camPitch;

    public static int scX, scY, scW, scH; // пиксели фреймбуфера, origin снизу-слева
    public static Vec3d landing;
    public static boolean live;
    public static boolean shown;

    private static float t = 0f;
    private static long lastNs = System.nanoTime();

    public static boolean prepare() {
        PearlCam m = PearlCam.INSTANCE;
        if (m == null || !m.isEnabled()) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null || mc.getCameraEntity() == null) return false;
        PlayerEntity p = mc.player;

        Vec3d camPos, fwd;
        landing = null;
        live = false;

        EnderPearlEntity rp = m.followReal() ? realPearl(mc, p) : null;
        if (rp != null) {
            live = true;
            camPos = new Vec3d(rp.getX(), rp.getY() + 0.2, rp.getZ());
            Vec3d v = rp.getVelocity();
            fwd = v.lengthSquared() < 1e-6 ? new Vec3d(0, -0.2, 0) : v.normalize();
            landing = landingOf(mc, new Vec3d(rp.getX(), rp.getY(), rp.getZ()), v, p);
        } else {
            if (m.onlyHolding() && !holding(p)) return false;
            Vec3d start = new Vec3d(p.getX(), p.getEyeY() - 0.1, p.getZ());
            double ry = Math.toRadians(p.getYaw()), rp2 = Math.toRadians(p.getPitch());
            Vec3d dir = new Vec3d(-Math.sin(ry) * Math.cos(rp2), -Math.sin(rp2), Math.cos(ry) * Math.cos(rp2)).normalize();
            Vec3d vel = dir.multiply(1.5);
            Vec3d pv = p.getVelocity();
            vel = vel.add(pv.x, p.isOnGround() ? 0 : pv.y, pv.z);
            List<Vec3d> path = path(mc, start, vel, p);
            if (path.size() < 2) return false;
            landing = path.get(path.size() - 1);
            long now = System.nanoTime();
            float dt = (float) ((now - lastNs) / 1e9);
            lastNs = now;
            t += dt / Math.max(0.5f, m.flightTime());
            if (t >= 1f) t -= 1f;
            int idx = Math.min(path.size() - 2, (int) (t * (path.size() - 1)));
            camPos = path.get(idx).add(0, 0.15, 0);
            fwd = path.get(idx + 1).subtract(path.get(idx));
            if (fwd.lengthSquared() < 1e-6) fwd = new Vec3d(0, -0.2, 0);
            fwd = fwd.normalize();
        }

        double horiz = Math.sqrt(fwd.x * fwd.x + fwd.z * fwd.z);
        camX = camPos.x; camY = camPos.y; camZ = camPos.z;
        camYaw = (float) Math.toDegrees(Math.atan2(-fwd.x, fwd.z));
        camPitch = (float) -Math.toDegrees(Math.atan2(fwd.y, horiz));

        return computeRect(mc, m);
    }

    private static boolean computeRect(MinecraftClient mc, PearlCam m) {
        Window win = mc.getWindow();
        double sf = win.getScaleFactor();
        int fbH = win.getFramebufferHeight();
        float sx = m.getScreenX(), sy = m.getScreenY() + 13 * m.getScale();
        float sw = m.getScaledWidth(), sh = m.getScaledHeight() - 13 * m.getScale();
        if (sw < 4 || sh < 4) return false;
        scX = (int) Math.round(sx * sf);
        scW = (int) Math.round(sw * sf);
        scH = (int) Math.round(sh * sf);
        scY = fbH - (int) Math.round((sy + sh) * sf);
        return scW > 0 && scH > 0;
    }

    private static boolean holding(PlayerEntity p) {
        return p.getMainHandStack().isOf(Items.ENDER_PEARL) || p.getOffHandStack().isOf(Items.ENDER_PEARL);
    }

    private static EnderPearlEntity realPearl(MinecraftClient mc, PlayerEntity p) {
        try {
            Box area = p.getBoundingBox().expand(90);
            EnderPearlEntity best = null;
            double bd = Double.MAX_VALUE;
            for (EnderPearlEntity e : mc.world.getEntitiesByClass(EnderPearlEntity.class, area, e -> true)) {
                double d = e.squaredDistanceTo(p);
                if (d < bd) { bd = d; best = e; }
            }
            return best;
        } catch (Throwable ignored) { return null; }
    }

    private static List<Vec3d> path(MinecraftClient mc, Vec3d pos, Vec3d vel, PlayerEntity p) {
        final double g = 0.03, drag = 0.99;
        List<Vec3d> path = new ArrayList<>();
        path.add(pos);
        for (int i = 0; i < 500; i++) {
            Vec3d next = pos.add(vel);
            BlockHitResult hit = mc.world.raycast(new RaycastContext(pos, next,
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK) { path.add(hit.getPos()); break; }
            pos = next; path.add(pos);
            vel = vel.multiply(drag); vel = new Vec3d(vel.x, vel.y - g, vel.z);
            if (pos.y < mc.world.getBottomY() - 8) break;
        }
        return path;
    }

    private static Vec3d landingOf(MinecraftClient mc, Vec3d pos, Vec3d vel, PlayerEntity p) {
        List<Vec3d> path = path(mc, pos, vel, p);
        return path.isEmpty() ? null : path.get(path.size() - 1);
    }
}
