package dev.ulian.aquasession.session;
//#if MC >= 1.21.11

import com.mojang.datafixers.util.Pair;
import dev.ulian.aquasession.mixin.BossBarHudAccessor;
import dev.ulian.aquasession.mixin.PlayerListS2CPacketAccessor;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.ClientBossBar;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.decoration.AbstractDecorationEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.CommonPlayerSpawnInfo;
import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkLoadDistanceS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkRenderDistanceCenterS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAttributesS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityEquipmentUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPassengersSetS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySetHeadYawS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusEffectS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityTrackerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExperienceBarUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket;
import net.minecraft.network.packet.s2c.play.HealthUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.InventoryS2CPacket;
import net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerAbilitiesS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardDisplayS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardObjectiveUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardScoreUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.TeamS2CPacket;
import net.minecraft.network.packet.s2c.play.UpdateSelectedSlotS2CPacket;
import net.minecraft.entity.EntityPosition;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardEntry;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.Team;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Rebuilds the host's current world as packets, so a guest can join mid-game. */
final class Snapshot {
    private Snapshot() {}

    static List<Packet<?>> build() {
        MinecraftClient mc = MinecraftClient.getInstance();
        SessionManager manager = SessionManager.get();
        ClientPlayerEntity player = mc.player;
        ClientWorld world = mc.world;
        ClientPlayNetworkHandler handler = mc.getNetworkHandler();
        List<Packet<?>> out = new ArrayList<>();

        // ---- join
        GameJoinS2CPacket join = manager.lastJoin();
        CommonPlayerSpawnInfo spawn = manager.lastSpawnInfo() != null ? manager.lastSpawnInfo() : join.commonPlayerSpawnInfo();
        spawn = new CommonPlayerSpawnInfo(
                spawn.dimensionType(),
                world.getRegistryKey(),
                spawn.seed(),
                mc.interactionManager.getCurrentGameMode(),
                mc.interactionManager.getPreviousGameMode(),
                spawn.isDebug(),
                spawn.isFlat(),
                spawn.lastDeathLocation(),
                spawn.portalCooldown(),
                spawn.seaLevel());
        out.add(new GameJoinS2CPacket(
                player.getId(),
                join.hardcore(),
                join.dimensionIds(),
                join.maxPlayers(),
                join.viewDistance(),
                join.simulationDistance(),
                join.reducedDebugInfo(),
                join.showDeathScreen(),
                join.doLimitedCrafting(),
                spawn,
                false));

        // ---- single-copy server state (commands, recipes, time, border, tab header...)
        out.addAll(manager.latestPackets());
        out.add(new PlayerAbilitiesS2CPacket(player.getAbilities()));

        // ---- tab list (needed before player entities, for skins)
        out.add(playerList(handler));

        // ---- position + chunks
        out.add(teleport(player, 1));
        ChunkPos center = player.getChunkPos();
        out.add(new ChunkRenderDistanceCenterS2CPacket(center.x, center.z));
        int radius = Math.max(2, Math.min(32, join.viewDistance()));
        Packet<?> loadDistance = null;
        for (Packet<?> p : manager.latestPackets()) if (p instanceof ChunkLoadDistanceS2CPacket) loadDistance = p;
        if (loadDistance instanceof ChunkLoadDistanceS2CPacket ld) radius = Math.max(2, Math.min(32, ld.getDistance()));
        radius = Math.max(radius, mc.options.getClampedViewDistance()) + 1;
        out.add(new GameStateChangeS2CPacket(GameStateChangeS2CPacket.INITIAL_CHUNKS_COMING, 0f));
        List<ChunkPos> chunks = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                chunks.add(new ChunkPos(center.x + dx, center.z + dz));
            }
        }
        chunks.sort(Comparator.comparingInt(c -> (c.x - center.x) * (c.x - center.x) + (c.z - center.z) * (c.z - center.z)));
        for (ChunkPos pos : chunks) {
            WorldChunk chunk = (WorldChunk) world.getChunkManager().getChunk(pos.x, pos.z, ChunkStatus.FULL, false);
            if (chunk == null || chunk.isEmpty()) continue;
            try {
                out.add(new ChunkDataS2CPacket(chunk, world.getLightingProvider(), null, null));
            } catch (Throwable t) {
                SessionManager.LOGGER.debug("[AquaSession] chunk {} skipped: {}", pos, t.toString());
            }
        }

        // ---- weather
        float rain = world.getRainGradient(1f);
        float thunder = world.getThunderGradient(1f);
        if (rain > 0f) {
            out.add(new GameStateChangeS2CPacket(GameStateChangeS2CPacket.RAIN_STARTED, 0f));
            out.add(new GameStateChangeS2CPacket(GameStateChangeS2CPacket.RAIN_GRADIENT_CHANGED, rain));
            out.add(new GameStateChangeS2CPacket(GameStateChangeS2CPacket.THUNDER_GRADIENT_CHANGED, thunder));
        }

        // ---- the host player itself
        DataTracker tracker = player.getDataTracker();
        List<DataTracker.SerializedEntry<?>> self = tracker.getChangedEntries();
        if (self != null && !self.isEmpty()) out.add(new EntityTrackerUpdateS2CPacket(player.getId(), self));
        try {
            out.add(new EntityAttributesS2CPacket(player.getId(), player.getAttributes().getAttributesToSend()));
        } catch (Throwable ignored) {
        }
        for (StatusEffectInstance effect : player.getStatusEffects()) {
            out.add(new EntityStatusEffectS2CPacket(player.getId(), effect, false));
        }
        out.add(new HealthUpdateS2CPacket(player.getHealth(), player.getHungerManager().getFoodLevel(),
                player.getHungerManager().getSaturationLevel()));
        out.add(new ExperienceBarUpdateS2CPacket(player.experienceProgress, player.totalExperience, player.experienceLevel));
        out.addAll(inventory(player));

        // ---- other entities
        List<Entity> spawned = new ArrayList<>();
        for (Entity e : world.getEntities()) {
            if (e == player) continue;
            try {
                out.add(spawn(e));
                List<DataTracker.SerializedEntry<?>> data = e.getDataTracker().getChangedEntries();
                if (data != null && !data.isEmpty()) out.add(new EntityTrackerUpdateS2CPacket(e.getId(), data));
                out.add(new EntitySetHeadYawS2CPacket(e, (byte) MathHelper.floor(e.getHeadYaw() * 256f / 360f)));
                if (e instanceof LivingEntity living) {
                    List<Pair<EquipmentSlot, ItemStack>> equipment = new ArrayList<>();
                    for (EquipmentSlot slot : EquipmentSlot.values()) {
                        ItemStack stack = living.getEquippedStack(slot);
                        if (!stack.isEmpty()) equipment.add(Pair.of(slot, stack.copy()));
                    }
                    if (!equipment.isEmpty()) out.add(new EntityEquipmentUpdateS2CPacket(e.getId(), equipment));
                    try {
                        out.add(new EntityAttributesS2CPacket(e.getId(), living.getAttributes().getAttributesToSend()));
                    } catch (Throwable ignored) {
                    }
                    for (StatusEffectInstance effect : living.getStatusEffects()) {
                        out.add(new EntityStatusEffectS2CPacket(e.getId(), effect, false));
                    }
                }
                spawned.add(e);
            } catch (Throwable t) {
                SessionManager.LOGGER.debug("[AquaSession] entity {} skipped: {}", e, t.toString());
            }
        }
        for (Entity e : spawned) {
            if (!e.getPassengerList().isEmpty()) out.add(new EntityPassengersSetS2CPacket(e));
        }
        if (!player.getPassengerList().isEmpty()) out.add(new EntityPassengersSetS2CPacket(player));

        // ---- scoreboard, boss bars
        out.addAll(scoreboard(world.getScoreboard()));
        try {
            Map<UUID, ClientBossBar> bars = ((BossBarHudAccessor) mc.inGameHud.getBossBarHud()).aquasession$getBossBars();
            for (ClientBossBar bar : bars.values()) out.add(BossBarS2CPacket.add(bar));
        } catch (Throwable ignored) {
        }

        // ---- an open chest / container
        out.addAll(openScreen(mc, player));
        return out;
    }

    static PlayerPositionLookS2CPacket teleport(ClientPlayerEntity player, int id) {
        return new PlayerPositionLookS2CPacket(id,
                new EntityPosition(player.getEntityPos(), Vec3d.ZERO, player.getYaw(), player.getPitch()),
                Set.of());
    }

    /** Moves a watching guest's camera to the host's eyes when the host moved or turned. */
    static void sendViewSync(GuestConnection guest, ClientPlayerEntity player, boolean force) {
        Vec3d pos = player.getEntityPos();
        float yaw = player.getYaw();
        float pitch = player.getPitch();
        if (!force && guest.lastPos != null && guest.lastPos.squaredDistanceTo(pos) < 1.0E-6
                && Math.abs(yaw - guest.lastYaw) < 0.01f && Math.abs(pitch - guest.lastPitch) < 0.01f) {
            return;
        }
        guest.lastPos = pos;
        guest.lastYaw = yaw;
        guest.lastPitch = pitch;
        guest.send(teleport(player, ++guest.teleportId));
        if (force) {
            for (Packet<?> p : inventory(player)) guest.send(p);
        }
    }

    static List<Packet<?>> inventory(ClientPlayerEntity player) {
        List<Packet<?>> out = new ArrayList<>();
        ScreenHandler h = player.playerScreenHandler;
        out.add(new InventoryS2CPacket(h.syncId, h.getRevision(), copy(h.getStacks()), h.getCursorStack().copy()));
        out.add(new UpdateSelectedSlotS2CPacket(player.getInventory().getSelectedSlot()));
        return out;
    }

    private static net.minecraft.util.collection.DefaultedList<ItemStack> copy(net.minecraft.util.collection.DefaultedList<ItemStack> stacks) {
        net.minecraft.util.collection.DefaultedList<ItemStack> list =
                net.minecraft.util.collection.DefaultedList.ofSize(stacks.size(), ItemStack.EMPTY);
        for (int i = 0; i < stacks.size(); i++) list.set(i, stacks.get(i).copy());
        return list;
    }

    private static List<Packet<?>> openScreen(MinecraftClient mc, ClientPlayerEntity player) {
        List<Packet<?>> out = new ArrayList<>();
        ScreenHandler h = player.currentScreenHandler;
        if (h == null || h == player.playerScreenHandler) return out;
        if (!(mc.currentScreen instanceof HandledScreen<?> screen)) return out;
        try {
            out.add(new OpenScreenS2CPacket(h.syncId, h.getType(), screen.getTitle()));
            out.add(new InventoryS2CPacket(h.syncId, h.getRevision(), copy(h.getStacks()), h.getCursorStack().copy()));
        } catch (Throwable ignored) {
            out.clear();
        }
        return out;
    }

    private static Packet<?> spawn(Entity e) {
        int data = 0;
        if (e instanceof FallingBlockEntity falling) {
            data = Block.getRawIdFromState(falling.getBlockState());
        } else if (e instanceof AbstractDecorationEntity deco) {
            data = deco.getHorizontalFacing().getIndex();
        } else if (e instanceof ProjectileEntity projectile) {
            Entity owner = projectile.getOwner();
            data = owner != null ? owner.getId() : 0;
        }
        return new EntitySpawnS2CPacket(e.getId(), e.getUuid(), e.getX(), e.getY(), e.getZ(),
                e.getPitch(), e.getYaw(), e.getType(), data, e.getVelocity(), e.getHeadYaw());
    }

    private static Packet<?> playerList(ClientPlayNetworkHandler handler) {
        Set<UUID> listed = new HashSet<>();
        for (PlayerListEntry entry : handler.getListedPlayerListEntries()) listed.add(entry.getProfile().id());
        List<PlayerListS2CPacket.Entry> entries = new ArrayList<>();
        for (PlayerListEntry entry : handler.getPlayerList()) {
            UUID id = entry.getProfile().id();
            entries.add(new PlayerListS2CPacket.Entry(id, entry.getProfile(), listed.contains(id), entry.getLatency(),
                    entry.getGameMode(), entry.getDisplayName(), entry.shouldShowHat(), entry.getListOrder(), null));
        }
        PlayerListS2CPacket packet = new PlayerListS2CPacket(EnumSet.of(
                PlayerListS2CPacket.Action.ADD_PLAYER,
                PlayerListS2CPacket.Action.UPDATE_GAME_MODE,
                PlayerListS2CPacket.Action.UPDATE_LISTED,
                PlayerListS2CPacket.Action.UPDATE_LATENCY,
                PlayerListS2CPacket.Action.UPDATE_DISPLAY_NAME,
                PlayerListS2CPacket.Action.UPDATE_HAT,
                PlayerListS2CPacket.Action.UPDATE_LIST_ORDER), Collections.emptyList());
        ((PlayerListS2CPacketAccessor) packet).aquasession$setEntries(entries);
        return packet;
    }

    private static List<Packet<?>> scoreboard(Scoreboard scoreboard) {
        List<Packet<?>> out = new ArrayList<>();
        try {
            for (ScoreboardObjective objective : scoreboard.getObjectives()) {
                out.add(new ScoreboardObjectiveUpdateS2CPacket(objective, ScoreboardObjectiveUpdateS2CPacket.ADD_MODE));
                for (ScoreboardEntry entry : scoreboard.getScoreboardEntries(objective)) {
                    out.add(new ScoreboardScoreUpdateS2CPacket(entry.owner(), objective.getName(), entry.value(),
                            Optional.ofNullable(entry.display()), Optional.ofNullable(entry.numberFormatOverride())));
                }
            }
            for (ScoreboardDisplaySlot slot : ScoreboardDisplaySlot.values()) {
                ScoreboardObjective objective = scoreboard.getObjectiveForSlot(slot);
                if (objective != null) out.add(new ScoreboardDisplayS2CPacket(slot, objective));
            }
            for (Team team : scoreboard.getTeams()) {
                out.add(TeamS2CPacket.updateTeam(team, true));
            }
        } catch (Throwable t) {
            SessionManager.LOGGER.debug("[AquaSession] scoreboard skipped: {}", t.toString());
        }
        return out;
    }
}

//#endif