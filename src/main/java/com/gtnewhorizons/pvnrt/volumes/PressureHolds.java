package com.gtnewhorizons.pvnrt.volumes;

import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/// Delays merging volumes that a block change has joined while their pressures are still far apart, so the gas rushes
/// through the gap instead of evening out instantly.
///
/// A held section keeps its old volumes. Each lower-pressure volume is linked to the highest-pressure one by a
/// temporary opening through the newly opened blocks, one m² per block, and ordinary bulk flow and mixing carry the gas
/// across. Once every link's two sides are within [#MERGE_THRESHOLD] of each other, the section is rebuilt normally and
/// the volumes merge.
public final class PressureHolds {

    private PressureHolds() { }

    /// Volumes merge once their pressures are within this fraction of the higher one.
    public static final double MERGE_THRESHOLD = 0.05;

    private static final ForgeDirection[] SIDES = ForgeDirection.VALID_DIRECTIONS;

    /// Old volumes that a rebuild would join into one, while their pressures are too far apart.
    ///
    /// @param high The old volume with the highest pressure, by index into the old section's volumes.
    /// @param others The rest, by index.
    /// @param opened The voxels joining them that were solid before.
    record Split(int high, @NotNull IntArrayList others, @NotNull IntArrayList opened) {}

    /// The joins a rebuild from `old` to `candidate` would make between old volumes whose pressures are too far apart.
    /// Empty if the section can be rebuilt straight away.
    static @NotNull ObjectArrayList<Split> findSplits(@NotNull GasSection old, @NotNull GasSection candidate) {
        Int2ObjectOpenHashMap<IntOpenHashSet> oldIdsByNewId = new Int2ObjectOpenHashMap<>();
        Int2ObjectOpenHashMap<IntArrayList> openedByNewId = new Int2ObjectOpenHashMap<>();

        for (int voxel = 0; voxel < candidate.voxelVolumeIds.length; voxel++) {
            int newId = candidate.voxelVolumeIds[voxel];

            if (newId == 0) continue;

            int oldId = old.voxelVolumeIds[voxel];

            if (oldId != 0) {
                oldIdsByNewId.computeIfAbsent(newId, id -> new IntOpenHashSet()).add(oldId);
            } else {
                openedByNewId.computeIfAbsent(newId, id -> new IntArrayList()).add(voxel);
            }
        }

        ObjectArrayList<Split> splits = new ObjectArrayList<>();

        for (Int2ObjectOpenHashMap.Entry<IntOpenHashSet> entry : oldIdsByNewId.int2ObjectEntrySet()) {
            IntOpenHashSet oldIds = entry.getValue();

            if (oldIds.size() < 2) continue;

            Split split = toSplit(old, oldIds, openedByNewId.get(entry.getIntKey()));

            if (split != null) {
                splits.add(split);
            }
        }

        return splits;
    }

    /// The split for old volumes joined into one, or null if their pressures are close enough to merge.
    private static @Nullable Split toSplit(GasSection old, IntOpenHashSet oldIds, @Nullable IntArrayList opened) {
        int high = -1;
        double highest = Double.NEGATIVE_INFINITY;
        double lowest = Double.POSITIVE_INFINITY;

        for (int oldId : oldIds) {
            double pressure = old.volumes.get(oldId - 1).mixture.getPressure();

            if (pressure > highest) {
                highest = pressure;
                high = oldId - 1;
            }

            lowest = Math.min(lowest, pressure);
        }

        if (isClose(highest, lowest)) return null;

        IntArrayList others = new IntArrayList();

        for (int oldId : oldIds) {
            if (oldId - 1 != high) {
                others.add(oldId - 1);
            }
        }

        return new Split(high, others, opened == null ? new IntArrayList() : opened);
    }

    /// Holds a section: links each split's lower-pressure volumes to its highest through the opened blocks, replacing
    /// any links from an earlier hold. Requirement: the section and its volumes are linked.
    static void hold(@NotNull GasNetwork network, @NotNull GasSection section, @NotNull SectionPos position,
                     @NotNull ObjectArrayList<Split> splits) {
        removeLinks(network, section);

        for (Split split : splits) {
            GasVolume high = section.volumes.get(split.high());
            double area = Math.max(1, split.opened().size());

            for (int i = 0; i < split.others().size(); i++) {
                int other = split.others().getInt(i);
                VolumeBorder link = network.addBorder(high, section.volumes.get(other), new OpeningPhysics(area),
                    null, null);
                HoleSite hole = findHole(section, position, split.opened(), split.high(), other);

                if (hole != null) {
                    link.setHole(hole);
                }

                section.holeLinks.add(link);
            }
        }
    }

    /// Whether every one of the held section's links has evened out enough to merge. Links whose volumes have left the
    /// network, because their chunk unloaded, count as settled.
    static boolean isSettled(@NotNull GasSection section) {
        for (VolumeBorder link : section.holeLinks) {
            if (link.getFirst().network == null || link.getSecond().network == null) continue;

            if (!isClose(link.getFirst().mixture.getPressure(), link.getSecond().mixture.getPressure())) return false;
        }

        return true;
    }

    static void removeLinks(@NotNull GasNetwork network, @NotNull GasSection section) {
        for (VolumeBorder link : section.holeLinks) {
            network.removeBorder(link);
        }

        section.holeLinks.clear();
    }

    private static boolean isClose(double a, double b) {
        return Math.abs(a - b) <= MERGE_THRESHOLD * Math.max(Math.abs(a), Math.abs(b));
    }

    /// An opened voxel next to the lower-pressure volume, and the direction into it, for showing the gas rushing
    /// through. Prefers a direction with the higher-pressure volume straight behind, so the gas shoots straight through
    /// a wall. Null if none of the opened voxels touch the lower-pressure volume, like when it's joined through a voxel
    /// opened elsewhere.
    private static @Nullable HoleSite findHole(GasSection section, SectionPos position, IntArrayList opened,
                                               int highIndex, int lowIndex) {
        HoleSite fallback = null;

        for (int i = 0; i < opened.size(); i++) {
            int voxel = opened.getInt(i);
            int x = voxel & 15;
            int y = voxel >> 8;
            int z = voxel >> 4 & 15;

            for (ForgeDirection side : SIDES) {
                if (getVolumeId(section, x + side.offsetX, y + side.offsetY, z + side.offsetZ) != lowIndex + 1) {
                    continue;
                }

                HoleSite hole = new HoleSite(position.chunkX() * 16 + x, position.sectionY() * 16 + y,
                    position.chunkZ() * 16 + z, side);

                if (getVolumeId(section, x - side.offsetX, y - side.offsetY, z - side.offsetZ) == highIndex + 1) {
                    return hole;
                }

                if (fallback == null) {
                    fallback = hole;
                }
            }
        }

        return fallback;
    }

    /// The volume id at a voxel of the section, or 0 if it's outside the section.
    private static int getVolumeId(GasSection section, int x, int y, int z) {
        if ((x | y | z) < 0 || x > 15 || y > 15 || z > 15) return 0;

        return section.voxelVolumeIds[y << 8 | z << 4 | x];
    }
}
