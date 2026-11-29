package com.gtnewhorizons.pvnrt.volumes;

import org.jetbrains.annotations.NotNull;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/// A link between an attached volume and the world gas at a block. The world gas is replaced whenever its section is
/// rebuilt or reloaded, so the link is stored by position and re-resolved into borders as the world changes; see
/// [WorldLinks].
public class WorldLink {

    private final AttachedVolume volume;
    private final int x;
    private final int y;
    private final int z;
    private final boolean worldIsFirst;
    private LinkSpec spec;

    /// The borders the link currently resolves to. Owned by [WorldLinks].
    final ObjectArrayList<VolumeBorder> borders = new ObjectArrayList<>();

    /// `worldIsFirst` puts the world on the borders' first side, which matters for pumps: the first side is the inlet.
    WorldLink(@NotNull AttachedVolume volume, int x, int y, int z, @NotNull LinkSpec spec, boolean worldIsFirst) {
        this.volume = volume;
        this.x = x;
        this.y = y;
        this.z = z;
        this.spec = spec;
        this.worldIsFirst = worldIsFirst;
    }

    public @NotNull AttachedVolume getVolume() {
        return volume;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getZ() {
        return z;
    }

    public boolean isWorldFirst() {
        return worldIsFirst;
    }

    public @NotNull LinkSpec getSpec() {
        return spec;
    }

    /// Changes what kind of link this is. Takes effect when the link is next resolved; see
    /// [WorldLinks#setSpec].
    void setSpec(@NotNull LinkSpec spec) {
        this.spec = spec;
    }

    /// Millijoules of pump work done across all of the link's borders this tick.
    public long getWork() {
        long work = 0;

        for (VolumeBorder border : borders) {
            work += border.getWork();
        }

        return work;
    }
}
