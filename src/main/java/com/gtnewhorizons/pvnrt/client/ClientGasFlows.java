package com.gtnewhorizons.pvnrt.client;

import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizons.pvnrt.api.GasAwareBlock;
import com.gtnewhorizons.pvnrt.flow.VisibleFlow;
import com.gtnewhorizons.pvnrt.flow.VisibleHole;
import com.gtnewhorizons.pvnrt.network.GasFlowsCodec.GasFlowsPacket;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;

/// Shows the gas flows the server sends as particles. Particles start a few blocks upstream of a border and travel
/// across it, so flows read as streams rather than appearing out of a section boundary.
@EventBusSubscriber(side = Side.CLIENT)
public final class ClientGasFlows {

    private ClientGasFlows() { }

    /// Particles per tick for each open face at 1 m/s. Scales with speed.
    private static final double SPAWN_RATE = 0.02;

    private static final int MAX_PER_FLOW = 4;

    /// Particles per tick for each m/s through a hole, how many a hole may spawn per tick, and how fast they may look.
    /// Holes get more and faster particles than ordinary flows, since they're short, violent releases.
    private static final double HOLE_SPAWN_RATE = 0.5;
    private static final int MAX_PER_HOLE = 10;
    private static final double MAX_HOLE_SPEED = 16;

    /// How far behind a hole, in blocks, its particles start.
    private static final double HOLE_UPSTREAM = 1.5;
    private static final int MAX_PER_TICK = 200;

    /// How far upstream, in blocks, particles start, and how far past the border they travel.
    private static final double UPSTREAM = 4;
    private static final double DOWNSTREAM = 4;

    /// The range particle speeds are clamped to, in blocks per second, so slow flows still visibly move and fast ones
    /// don't streak.
    private static final double MIN_VISUAL_SPEED = 0.5;
    private static final double MAX_VISUAL_SPEED = 8;

    /// Flows older than this are ignored, in case the server stops sending them.
    private static final long STALE_MILLIS = 2000;

    private static final Random RANDOM = new Random();

    /// Replaced by the network thread, read by the client thread.
    private static volatile @Nullable GasFlowsPacket latest;
    private static volatile long receivedAt;

    /// Replaces the flows being shown. Safe to call from the network thread.
    public static void update(@NotNull GasFlowsPacket packet) {
        latest = packet;
        receivedAt = System.currentTimeMillis();
    }

    @SubscribeEvent
    public static void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        latest = null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        Minecraft mc = Minecraft.getMinecraft();
        GasFlowsPacket packet = latest;

        if (packet == null || mc.theWorld == null || mc.isGamePaused()) return;
        if (packet.dimension() != mc.theWorld.provider.dimensionId) return;
        if (System.currentTimeMillis() - receivedAt > STALE_MILLIS) return;

        double settingScale = getSettingScale(mc.gameSettings.particleSetting);

        if (settingScale == 0) return;

        int budget = MAX_PER_TICK;

        for (VisibleHole hole : packet.holes()) {
            budget -= spawnHoleParticles(mc, hole, settingScale, budget);

            if (budget <= 0) return;
        }

        for (VisibleFlow flow : packet.flows()) {
            budget -= spawnParticles(mc, flow, settingScale, budget);

            if (budget <= 0) break;
        }
    }

    /// All, decreased, minimal.
    private static double getSettingScale(int particleSetting) {
        return switch (particleSetting) {
            case 0 -> 1;
            case 1 -> 0.4;
            default -> 0;
        };
    }

    /// Spawns this tick's particles for one flow. Returns how many were spawned.
    private static int spawnParticles(Minecraft mc, VisibleFlow flow, double settingScale, int budget) {
        int faceCount = flow.getFaceCount();

        if (faceCount == 0) return 0;

        double rate = Math.abs(flow.velocity()) * faceCount * SPAWN_RATE * settingScale;
        int count = (int) rate + (RANDOM.nextDouble() < rate % 1 ? 1 : 0);

        count = Math.min(count, Math.min(MAX_PER_FLOW, budget));

        for (int i = 0; i < count; i++) {
            spawnParticle(mc, flow, faceCount);
        }

        return count;
    }

    private static void spawnParticle(Minecraft mc, VisibleFlow flow, int faceCount) {
        ForgeDirection side = flow.getSide();
        int direction = flow.velocity() > 0 ? 1 : -1;
        double[] point = pickFacePoint(flow, side, pickFace(flow.faces(), RANDOM.nextInt(faceCount)));

        double speed = Math.max(MIN_VISUAL_SPEED, Math.min(MAX_VISUAL_SPEED, Math.abs(flow.velocity()))) / 20;
        double dirX = side.offsetX * direction;
        double dirY = side.offsetY * direction;
        double dirZ = side.offsetZ * direction;

        double upstream = RANDOM.nextDouble() * UPSTREAM;
        double startX = point[0] - dirX * upstream;
        double startY = point[1] - dirY * upstream;
        double startZ = point[2] - dirZ * upstream;

        if (isGasTight(mc.theWorld, startX, startY, startZ)) {
            upstream = 0.05;
            startX = point[0] - dirX * upstream;
            startY = point[1] - dirY * upstream;
            startZ = point[2] - dirZ * upstream;
        }

        int maxAge = (int) Math.max(1, (upstream + RANDOM.nextDouble() * DOWNSTREAM) / speed);

        mc.effectRenderer.addEffect(new GasFlowParticle(mc.theWorld, startX, startY, startZ,
            dirX * speed, dirY * speed, dirZ * speed, flow.color(), maxAge));
    }

    /// Spawns this tick's particles for gas rushing through a hole: a jet starting just behind the hole and shooting out
    /// the other side, faster than ordinary flows are allowed to look. Returns how many were spawned.
    private static int spawnHoleParticles(Minecraft mc, VisibleHole hole, double settingScale, int budget) {
        double rate = Math.abs(hole.velocity()) * HOLE_SPAWN_RATE * settingScale;
        int count = (int) rate + (RANDOM.nextDouble() < rate % 1 ? 1 : 0);

        count = Math.min(count, Math.min(MAX_PER_HOLE, budget));

        ForgeDirection side = hole.getSide();
        int direction = hole.velocity() > 0 ? 1 : -1;
        double speed = Math.max(MIN_VISUAL_SPEED, Math.min(MAX_HOLE_SPEED, Math.abs(hole.velocity()))) / 20;
        double dirX = side.offsetX * direction;
        double dirY = side.offsetY * direction;
        double dirZ = side.offsetZ * direction;

        for (int i = 0; i < count; i++) {
            double upstream = RANDOM.nextDouble() * HOLE_UPSTREAM;
            double startX = hole.x() + 0.5 + jitter(side.offsetX) - dirX * upstream;
            double startY = hole.y() + 0.5 + jitter(side.offsetY) - dirY * upstream;
            double startZ = hole.z() + 0.5 + jitter(side.offsetZ) - dirZ * upstream;
            int maxAge = (int) Math.max(1, (upstream + RANDOM.nextDouble() * DOWNSTREAM) / speed);

            mc.effectRenderer.addEffect(new GasFlowParticle(mc.theWorld, startX, startY, startZ, dirX * speed,
                dirY * speed, dirZ * speed, hole.color(), maxAge));
        }

        return count;
    }

    /// A random offset across the hole, or none along the direction of flow.
    private static double jitter(int alongFlow) {
        return alongFlow == 0 ? (RANDOM.nextDouble() - 0.5) * 0.9 : 0;
    }

    /// The index of the `n`th set bit in the face mask.
    private static int pickFace(long[] faces, int n) {
        for (int word = 0; word < faces.length; word++) {
            int bits = Long.bitCount(faces[word]);

            if (n < bits) {
                long remaining = faces[word];

                for (int i = 0; i < n; i++) {
                    remaining &= remaining - 1;
                }

                return word * 64 + Long.numberOfTrailingZeros(remaining);
            }

            n -= bits;
        }

        throw new IllegalArgumentException("Face mask has fewer set bits than requested");
    }

    /// A random point on one voxel face of the border, in world coordinates. Inverts the bit layout of
    /// [com.gtnewhorizons.pvnrt.volumes.GasVolume#sideMasks]: `z<<4|x` for up and down, `y<<4|x` for north and south,
    /// `y<<4|z` for east and west.
    private static double[] pickFacePoint(VisibleFlow flow, ForgeDirection side, int bit) {
        double originX = flow.position().chunkX() * 16.0;
        double originY = flow.position().sectionY() * 16.0;
        double originZ = flow.position().chunkZ() * 16.0;

        int low = bit & 15;
        int high = bit >> 4;
        double u = RANDOM.nextDouble();
        double v = RANDOM.nextDouble();

        return switch (side) {
            case UP, DOWN -> new double[] {
                originX + low + u, originY + (side == ForgeDirection.UP ? 16 : 0), originZ + high + v };
            case NORTH, SOUTH -> new double[] {
                originX + low + u, originY + high + v, originZ + (side == ForgeDirection.SOUTH ? 16 : 0) };
            case WEST, EAST -> new double[] {
                originX + (side == ForgeDirection.EAST ? 16 : 0), originY + high + v, originZ + low + u };
            default -> throw new IllegalArgumentException("Flow has no side");
        };
    }

    private static boolean isGasTight(World world, double x, double y, double z) {
        int blockX = MathHelper.floor_double(x);
        int blockY = MathHelper.floor_double(y);
        int blockZ = MathHelper.floor_double(z);
        Block block = world.getBlock(blockX, blockY, blockZ);
        int meta = world.getBlockMetadata(blockX, blockY, blockZ);

        return ((GasAwareBlock) block).pvnrt$getBlockVolume(world, blockX, blockY, blockZ, meta) == 0;
    }
}
