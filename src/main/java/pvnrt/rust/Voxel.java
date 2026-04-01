package pvnrt.rust;

public class Voxel implements VoxelLike {

    public int data;

    public Voxel(int data) {
        this.data = data;
    }

    @Override
    public int getGasPointer() {
        return data & GAS_POINTER_MASK;
    }

    @Override
    public void setGasPointer(int pointer) {
        data = data & ~GAS_POINTER_MASK | (pointer & GAS_POINTER_MASK);
    }

    @Override
    public boolean hasGasPointer() {
        return (data & GAS_POINTER_PRESENCE) != 0;
    }

    @Override
    public void setHasGasPointer(boolean hasPointer) {
        data = data & ~GAS_POINTER_PRESENCE | (hasPointer ? GAS_POINTER_PRESENCE : 0);
    }

    @Override
    public boolean isAtmosphere() {
        return (data & IS_ATMOSPHERE) != 0;
    }

    @Override
    public void setIsAtmosphere(boolean isAtmosphere) {
        data = data & ~IS_ATMOSPHERE | (isAtmosphere ? IS_ATMOSPHERE : 0);
    }

    @Override
    public int getOcclusionMask() {
        return (data & OCCLUSION_MASK_MASK) >> OCCLUSION_SHIFT;
    }

    @Override
    public void setOcclusionMask(int mask) {
        data = data & ~OCCLUSION_MASK_MASK | ((mask << OCCLUSION_SHIFT) & OCCLUSION_MASK_MASK);
    }

    @Override
    public int getPackedVolume() {
        return (data & VOLUME_MASK) >> VOLUME_SHIFT;
    }

    @Override
    public void setPackedVolume(int volume) {
        data = data & ~VOLUME_MASK | ((volume << VOLUME_SHIFT) & VOLUME_MASK);
    }
}
