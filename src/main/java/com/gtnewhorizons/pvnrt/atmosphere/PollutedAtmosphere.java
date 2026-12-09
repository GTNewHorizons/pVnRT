package com.gtnewhorizons.pvnrt.atmosphere;

import static com.gtnewhorizons.pvnrt.thermo.GasUnits.GAS_CONSTANT;

import javax.annotation.Nonnegative;

import net.minecraft.world.ChunkCoordIntPair;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;
import com.gtnewhorizons.pvnrt.volumes.VolumeBorder;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/// An atmosphere that remembers what's vented into it. Clean air is still infinite, but anything that differs from it
/// (smoke, sulfur dioxide, oxygen used up by burning) is tracked per region of [#REGION_CHUNKS] by [#REGION_CHUNKS]
/// chunks, as an excess over clean air in [PollutionData], saved with the world.
///
/// Each region's pollution is spread through a mixing layer [#MIXING_LAYER_HEIGHT] deep, which holds billions of moles
/// of air, so a single factory takes a long time to make a region noticeably dirty. The air the sky offers is clean air
/// with its composition shifted by the region's pollution, at clean air's pressure and temperature: pollution changes
/// what the air is made of, not how much there is.
///
/// Every [#UPDATE_INTERVAL] ticks each gas's excess decays by its [Gas#getAtmosphericHalfLife], and in regions where it's
/// raining, also by its [Gas#getRainHalfLife], so storms wash out gases like sulfur dioxide. Every region also exchanges
/// a little with its four neighbours, so pollution drifts outward and thins but is never destroyed by spreading.
/// Regions whose pollution has all but gone are forgotten.
///
/// Not thread safe. Used on the server thread, and by the gas tick while the server thread waits for it.
public class PollutedAtmosphere implements Atmosphere {

    /// Chunks along each side of a region.
    public static final int REGION_CHUNKS = 16;

    /// Metres of air above a region that its pollution mixes through. Real air pollution mostly stays below the first
    /// kilometre or so, under the temperature inversion that traps smog.
    public static final double MIXING_LAYER_HEIGHT = 1000;

    /// Ticks between decaying and spreading pollution.
    public static final int UPDATE_INTERVAL = 1200;

    /// The fraction of the difference in each gas's excess two neighbouring regions exchange per update.
    public static final double SPREAD_FRACTION = 0.02;

    /// Regions with less than this many micromoles of every gas's excess are forgotten, as are spreads smaller than it.
    public static final long NEGLIGIBLE = 1_000_000;

    private static final int REGION_SHIFT = Integer.numberOfTrailingZeros(REGION_CHUNKS);
    private static final int[][] NEIGHBOURS = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };

    private final BaselineAtmosphere baseline;
    private final PollutionData data;
    private final double layerMoles;

    /// The air shared by every sky volume in a region at each height, updated in place when the region's pollution
    /// changes, so sky volumes made earlier see the change.
    private final Long2ObjectOpenHashMap<Int2ObjectOpenHashMap<GasMixture>> airByRegion = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet changedRegions = new LongOpenHashSet();
    private LongOpenHashSet untakenAirChanges = new LongOpenHashSet();
    private int ticksSinceUpdate;

    public PollutedAtmosphere(@NotNull BaselineAtmosphere baseline, @NotNull PollutionData data) {
        this.baseline = baseline;
        this.data = data;

        double blocks = REGION_CHUNKS * 16.0;
        double layerVolume = blocks * blocks * MIXING_LAYER_HEIGHT;

        this.layerMoles = baseline.getSeaLevelPressure() * layerVolume / (GAS_CONSTANT * baseline.getTemperature());
    }

    /// The region holding a chunk, keyed like [PollutionData#getRegion].
    public static long getRegionKey(int chunkX, int chunkZ) {
        return ChunkCoordIntPair.chunkXZ2Int(chunkX >> REGION_SHIFT, chunkZ >> REGION_SHIFT);
    }

    /// The pollution of the region holding a chunk, or null if it's clean.
    public @Nullable PollutionRegion getPollution(int chunkX, int chunkZ) {
        return data.getRegion(getRegionKey(chunkX, chunkZ));
    }

    /// Moles of air in a region's mixing layer, for turning excesses into concentrations.
    public double getLayerMoles() {
        return layerMoles;
    }

    @Override
    public @NotNull GasMixture getAir(int chunkX, int sectionY, int chunkZ) {
        long key = getRegionKey(chunkX, chunkZ);
        Int2ObjectOpenHashMap<GasMixture> byHeight = airByRegion.computeIfAbsent(key,
            k -> new Int2ObjectOpenHashMap<>());
        GasMixture air = byHeight.get(sectionY);

        if (air == null) {
            air = composeAir(key, sectionY);
            byHeight.put(sectionY, air);
        }

        return air;
    }

    @Override
    public @NotNull GasMixture getCleanAir(int chunkX, int sectionY, int chunkZ) {
        return baseline.getAir(chunkX, sectionY, chunkZ);
    }

    @Override
    public void absorb(int chunkX, int sectionY, int chunkZ, @NotNull VolumeBorder border, int sign) {
        PollutionRegion region = data.getOrCreateRegion(getRegionKey(chunkX, chunkZ));
        long total = 0;

        for (int i = 0; i < border.getFlowCount(); i++) {
            long amount = sign * border.getFlowAmount(i);

            region.add(border.getFlowGas(i), amount);
            total += amount;
        }

        subtractCleanAir(region, total);
        markChanged(getRegionKey(chunkX, chunkZ));
    }

    @Override
    public void release(int chunkX, int sectionY, int chunkZ, @NotNull GasMixture gas) {
        PollutionRegion region = data.getOrCreateRegion(getRegionKey(chunkX, chunkZ));

        for (int i = 0; i < gas.getSpeciesCount(); i++) {
            region.add(gas.getGas(i), gas.getAmount(i));
        }

        subtractCleanAir(region, gas.getTotalAmount());
        markChanged(getRegionKey(chunkX, chunkZ));
    }

    @Override
    public long getExcess(int chunkX, int chunkZ, @NotNull Gas gas) {
        PollutionRegion region = getPollution(chunkX, chunkZ);

        return region == null ? 0 : region.getExcess(gas);
    }

    @Override
    public double getLayerMoles(int chunkX, int chunkZ) {
        return layerMoles;
    }

    @Override
    public long removeExcess(int chunkX, int chunkZ, @NotNull Gas gas, @Nonnegative long amount) {
        long key = getRegionKey(chunkX, chunkZ);
        PollutionRegion region = data.getRegion(key);

        if (region == null) return 0;

        long removed = Math.min(amount, Math.max(0, region.getExcess(gas)));

        if (removed == 0) return 0;

        region.add(gas, -removed);
        subtractCleanAir(region, -removed);
        markChanged(key);

        return removed;
    }

    /// Decays and spreads pollution every [#UPDATE_INTERVAL] ticks, then refreshes the air of every region that changed.
    /// Assumption: called once per tick on the server thread, after the world's gas tick.
    @Override
    public void tick(@NotNull RegionWeather weather) {
        if (++ticksSinceUpdate >= UPDATE_INTERVAL) {
            ticksSinceUpdate = 0;
            decay(weather);
            spread();
            forgetNegligibleRegions();
        }

        refreshChangedAir();
    }

    /// Takes the clean air in what crossed out of the totals, leaving only how it differed from clean air: `total`
    /// micromoles of clean air would have brought each gas in its clean fraction.
    private void subtractCleanAir(PollutionRegion region, long total) {
        for (int i = 0; i < baseline.getGasCount(); i++) {
            Gas gas = baseline.getGas(i);

            region.add(gas, -Math.round(total * baseline.getFraction(gas)));
        }
    }

    private void markChanged(long key) {
        changedRegions.add(key);
        data.markDirty();
    }

    /// Decays every region's pollution, faster where it's raining. The weather is sampled once per update, so a region
    /// counts as rained on for the whole update if it's raining when the update happens.
    private void decay(RegionWeather weather) {
        for (Long2ObjectMap.Entry<PollutionRegion> entry : data.getRegions().long2ObjectEntrySet()) {
            long key = entry.getLongKey();

            entry.getValue().decay(UPDATE_INTERVAL, weather.isRaining((int) key, (int) (key >>> 32)));
            markChanged(key);
        }
    }

    /// Each region exchanges [#SPREAD_FRACTION] of the difference in each gas with each neighbour. Worked out for every
    /// pair before any is applied, so the result doesn't depend on the order regions are visited in. Neighbours with no
    /// pollution yet are created when enough spreads into them.
    private void spread() {
        Long2ObjectOpenHashMap<Reference2LongOpenHashMap<Gas>> changes = new Long2ObjectOpenHashMap<>();

        for (Long2ObjectMap.Entry<PollutionRegion> entry : data.getRegions().long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            int regionX = (int) key;
            int regionZ = (int) (key >>> 32);

            for (int[] offset : NEIGHBOURS) {
                long neighbourKey = ChunkCoordIntPair.chunkXZ2Int(regionX + offset[0], regionZ + offset[1]);
                PollutionRegion neighbour = data.getRegion(neighbourKey);

                // Pairs of existing regions are handled once, from the region to the west or north.
                if (neighbour != null && (offset[0] < 0 || offset[1] < 0)) continue;

                addSpread(changes, key, entry.getValue(), neighbourKey, neighbour);
            }
        }

        for (Long2ObjectMap.Entry<Reference2LongOpenHashMap<Gas>> entry : changes.long2ObjectEntrySet()) {
            PollutionRegion region = data.getOrCreateRegion(entry.getLongKey());

            for (Reference2LongMap.Entry<Gas> change : entry.getValue().reference2LongEntrySet()) {
                region.add(change.getKey(), change.getLongValue());
            }

            markChanged(entry.getLongKey());
        }
    }

    private static void addSpread(Long2ObjectOpenHashMap<Reference2LongOpenHashMap<Gas>> changes, long key,
                                  PollutionRegion region, long neighbourKey, @Nullable PollutionRegion neighbour) {
        ReferenceOpenHashSet<Gas> gases = new ReferenceOpenHashSet<>(region.getExcesses().keySet());

        if (neighbour != null) {
            gases.addAll(neighbour.getExcesses().keySet());
        }

        for (Gas gas : gases) {
            long difference = region.getExcess(gas) - (neighbour == null ? 0 : neighbour.getExcess(gas));
            long moved = Math.round(difference * SPREAD_FRACTION);

            if (Math.abs(moved) < NEGLIGIBLE) continue;

            changes.computeIfAbsent(key, k -> new Reference2LongOpenHashMap<>()).addTo(gas, -moved);
            changes.computeIfAbsent(neighbourKey, k -> new Reference2LongOpenHashMap<>()).addTo(gas, moved);
        }
    }

    private void forgetNegligibleRegions() {
        LongArrayList forgotten = new LongArrayList();

        for (Long2ObjectMap.Entry<PollutionRegion> entry : data.getRegions().long2ObjectEntrySet()) {
            if (entry.getValue().isNegligible(NEGLIGIBLE)) {
                forgotten.add(entry.getLongKey());
            }
        }

        for (int i = 0; i < forgotten.size(); i++) {
            data.removeRegion(forgotten.getLong(i));
            markChanged(forgotten.getLong(i));
        }
    }

    @Override
    public @Nullable ChunkFilter takeAirChanges() {
        if (untakenAirChanges.isEmpty()) return null;

        LongOpenHashSet taken = untakenAirChanges;

        untakenAirChanges = new LongOpenHashSet();

        return (chunkX, chunkZ) -> taken.contains(getRegionKey(chunkX, chunkZ));
    }

    /// Updates the shared air of every region whose pollution changed, in place.
    private void refreshChangedAir() {
        for (long key : changedRegions) {
            Int2ObjectOpenHashMap<GasMixture> byHeight = airByRegion.get(key);

            if (byHeight == null) continue;

            untakenAirChanges.add(key);

            for (Int2ObjectOpenHashMap.Entry<GasMixture> entry : byHeight.int2ObjectEntrySet()) {
                GasMixture air = entry.getValue();

                air.set(composeAir(key, entry.getIntKey()));
                air.getPressure();
            }
        }

        changedRegions.clear();
    }

    /// Clean air at this height with its composition shifted by the region's pollution, at the same pressure. Gases used
    /// up past nothing count as none. Already solved, like [Atmosphere#getAir] requires.
    private GasMixture composeAir(long key, int sectionY) {
        GasMixture clean = baseline.getAir(0, sectionY, 0);
        PollutionRegion region = data.getRegion(key);

        if (region == null) {
            GasMixture air = clean.copy();

            air.getPressure();

            return air;
        }

        Reference2LongOpenHashMap<Gas> layer = new Reference2LongOpenHashMap<>();

        for (int i = 0; i < baseline.getGasCount(); i++) {
            Gas gas = baseline.getGas(i);

            layer.put(gas, GasUnits.toMicromoles(layerMoles * baseline.getFraction(gas)));
        }

        for (Reference2LongMap.Entry<Gas> entry : region.getExcesses().reference2LongEntrySet()) {
            layer.addTo(entry.getKey(), entry.getLongValue());
        }

        long layerTotal = 0;

        for (long amount : layer.values()) {
            layerTotal += Math.max(amount, 0);
        }

        double scale = (double) clean.getTotalAmount() / layerTotal;
        GasMixture air = new GasMixture(SKY_VOLUME);

        for (Reference2LongMap.Entry<Gas> entry : layer.reference2LongEntrySet()) {
            long amount = Math.round(Math.max(entry.getLongValue(), 0) * scale);

            if (amount > 0) {
                air.add(entry.getKey(), amount,
                    GasMixture.getIdealEnergy(entry.getKey(), amount, baseline.getTemperature()));
            }
        }

        air.getPressure();

        return air;
    }
}
