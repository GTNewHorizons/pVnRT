package com.gtnewhorizons.pvnrt.flow;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.network.GasFlowsCodec.GasFlowsPacket;
import com.gtnewhorizons.pvnrt.network.NetworkChannel;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;
import com.gtnewhorizons.pvnrt.volumes.GasSection;
import com.gtnewhorizons.pvnrt.volumes.GasVolume;
import com.gtnewhorizons.pvnrt.volumes.HoleSite;
import com.gtnewhorizons.pvnrt.volumes.OpeningPhysics;
import com.gtnewhorizons.pvnrt.volumes.SectionPos;
import com.gtnewhorizons.pvnrt.volumes.Sections;
import com.gtnewhorizons.pvnrt.volumes.VolumeBorder;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/// Sends each player the gas flows near them, so their client can show them as particles.
///
/// Assumption: called on the server thread while no gas tick is running, so borders and mixtures don't change while
/// they're read.
public final class FlowSync {

    private FlowSync() { }

    /// Ticks between updates.
    public static final int SYNC_INTERVAL = 10;

    /// Sections around the player, on each axis, whose flows are sent.
    public static final int RADIUS = 2;

    /// Flows slower than this, in m/s, aren't sent.
    public static final double MIN_SPEED = 0.01;

    private static final VisibleFlow[] NO_FLOWS = new VisibleFlow[0];
    private static final VisibleHole[] NO_HOLES = new VisibleHole[0];

    private static final ObjectArrayList<VisibleFlow> FLOWS = new ObjectArrayList<>();
    private static final ObjectArrayList<VisibleHole> HOLES = new ObjectArrayList<>();

    /// Sends the world's players their nearby flows, every [#SYNC_INTERVAL] ticks.
    public static void onServerTick(@NotNull WorldServer world, int tickCounter) {
        if (tickCounter % SYNC_INTERVAL != 0) return;

        for (EntityPlayer entity : world.playerEntities) {
            if (!(entity instanceof EntityPlayerMP player)) continue;

            NetworkChannel.CHANNEL.sendToPlayer(collectFlows(world, getSection(player)), player);
        }
    }

    private static GasFlowsPacket collectFlows(WorldServer world, SectionPos center) {
        FLOWS.clear();
        HOLES.clear();

        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                Chunk chunk = Sections.getLoadedChunk(world.theChunkProviderServer, center.chunkX() + dx,
                    center.chunkZ() + dz);

                if (chunk == null) continue;

                for (int dy = -RADIUS; dy <= RADIUS; dy++) {
                    GasSection section = Sections.getSection(Sections.getStorage(chunk, center.sectionY() + dy));

                    if (section != null) {
                        collectFlows(section, center);
                    }
                }
            }
        }

        GasFlowsPacket packet = new GasFlowsPacket(world.provider.dimensionId, FLOWS.toArray(NO_FLOWS),
            HOLES.toArray(NO_HOLES));

        FLOWS.clear();
        HOLES.clear();

        return packet;
    }

    /// Adds the flows across the section's borders. Each border on a section face is added by its first volume's
    /// section, unless that section is out of range, so borders on the edge of the range are still sent once. Holes are
    /// inside one section, so they're added by their first volume.
    private static void collectFlows(GasSection section, SectionPos center) {
        for (GasVolume volume : section.volumes) {
            for (VolumeBorder border : volume.borders) {
                if (border.getHole() != null) {
                    if (border.getFirst() == volume) {
                        addHole(border);
                    }

                    continue;
                }

                SectionPos position = border.getPosition();

                if (position == null) continue;
                if (border.getFirst() != volume && position.isWithin(center, RADIUS)) continue;

                addFlow(border, position);
            }
        }
    }

    private static void addFlow(VolumeBorder border, SectionPos position) {
        Appearance appearance = getAppearance(border);

        if (appearance == null) return;

        long[] faces = new long[4];

        for (int word = 0; word < faces.length; word++) {
            faces[word] = border.getFaceBits(word);
        }

        FLOWS.add(new VisibleFlow(position, border.getSide().ordinal(), faces, appearance.velocity(),
            appearance.color()));
    }

    private static void addHole(VolumeBorder border) {
        Appearance appearance = getAppearance(border);

        if (appearance == null) return;

        HoleSite hole = border.getHole();

        HOLES.add(new VisibleHole(hole.x(), hole.y(), hole.z(), hole.side().ordinal(), appearance.velocity(),
            appearance.color()));
    }

    /// How fast and in what colour gas flows across an opening.
    private record Appearance(float velocity, int color) {}

    /// The opening's smoothed bulk flow as seen by players, or null if it's too slow or too faint to show, or isn't an
    /// opening. The speed is the flow rate divided by the source gas's molar density and the opening's area:
    /// `v = ṅ / (ρ·A)`, signed like the flow.
    private static @Nullable Appearance getAppearance(VolumeBorder border) {
        double flow = border.getSmoothedBulkFlow();

        if (flow == 0 || !(border.getPhysics() instanceof OpeningPhysics opening)) return null;

        GasMixture source = flow > 0 ? border.getFirst().mixture : border.getSecond().mixture;

        if (source.isEmpty()) return null;

        double density = GasUnits.toMoles(source.getTotalAmount()) / GasUnits.toCubicMetres(source.getVolume());
        double molesPerSecond = GasUnits.toMoles(Math.round(Math.abs(flow))) * 20;
        double speed = molesPerSecond / (density * opening.getArea());

        if (speed < MIN_SPEED) return null;

        int color = FlowColors.blend(source);

        if (color >>> 24 == 0) return null;

        return new Appearance((float) Math.copySign(speed, flow), color);
    }

    private static SectionPos getSection(EntityPlayerMP player) {
        return new SectionPos(
            MathHelper.floor_double(player.posX) >> 4,
            MathHelper.floor_double(player.posY) >> 4,
            MathHelper.floor_double(player.posZ) >> 4);
    }
}
