package com.gtnewhorizons.pvnrt.volumes;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;

/// A section of open sky on the far side of a border, standing in for a [GasVolume] so sky borders use the same flow
/// code as any other. Its mixture is the shared air from [Atmosphere#getAir], which never changes: instead of applying
/// flows to it, they are reported to the atmosphere with [#report]. Sky between sections is always a border's second
/// side; a world link can put it on either side, like a fan drawing air from the sky.
public class SkyVolume extends GasVolume {

    /// The sky is open on every face, so a border's shared faces are just the real volume's open faces. Shared between
    /// every sky volume and never written.
    private static final long[][] ALL_SIDES = {
        { -1, -1, -1, -1 }, { -1, -1, -1, -1 }, { -1, -1, -1, -1 },
        { -1, -1, -1, -1 }, { -1, -1, -1, -1 }, { -1, -1, -1, -1 }
    };

    private final Atmosphere atmosphere;
    private final int chunkX;
    private final int sectionY;
    private final int chunkZ;

    public SkyVolume(@NotNull Atmosphere atmosphere, int chunkX, int sectionY, int chunkZ) {
        super(atmosphere.getAir(chunkX, sectionY, chunkZ), ALL_SIDES);

        this.atmosphere = atmosphere;
        this.chunkX = chunkX;
        this.sectionY = sectionY;
        this.chunkZ = chunkZ;
    }

    /// Reports one border's flows this tick to the atmosphere. Writes to state shared by the whole world, so borders
    /// must be reported on one thread. Requirement: this is one of the border's sides.
    public void report(@NotNull VolumeBorder border) {
        atmosphere.absorb(chunkX, sectionY, chunkZ, border, border.getSecond() == this ? 1 : -1);
    }

    /// Sky volumes are never ticked as volumes: their flows go to [#report] instead.
    @Override
    public void applyBorderFlows() {
        throw new UnsupportedOperationException("Sky volumes report their flows instead of applying them");
    }

    public boolean isIn(@NotNull Atmosphere.ChunkFilter chunks) {
        return chunks.contains(chunkX, chunkZ);
    }

    /// Whether this piece of sky is in the given chunk column.
    public boolean isInChunk(int chunkX, int chunkZ) {
        return this.chunkX == chunkX && this.chunkZ == chunkZ;
    }
}
