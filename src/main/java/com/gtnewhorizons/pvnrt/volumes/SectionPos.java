package com.gtnewhorizons.pvnrt.volumes;

/// A section's position in section coordinates. `sectionY` may be any int, so this works with Cubic Chunks.
public record SectionPos(int chunkX, int sectionY, int chunkZ) {

    /// Whether `other` is within `radius` sections of this one on every axis.
    public boolean isWithin(SectionPos other, int radius) {
        return Math.abs(chunkX - other.chunkX) <= radius
            && Math.abs(sectionY - other.sectionY) <= radius
            && Math.abs(chunkZ - other.chunkZ) <= radius;
    }
}
