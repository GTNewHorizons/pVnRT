package pvnrt.rust;

public interface VoxelLike {

    int GAS_POINTER_MASK = 0b1111_1111_1111;
    int GAS_POINTER_PRESENCE = 0b1 << 12;
    int IS_ATMOSPHERE = 0b1 << 13;
    int OCCLUSION_SHIFT = 14;
    int OCCLUSION_MASK_MASK = 0b11_1111 << OCCLUSION_SHIFT;
    int VOLUME_SHIFT = 20;
    int VOLUME_MASK = 0b1111 << VOLUME_SHIFT;

    float VOLUME_QUANTA = 1f / 15f;
    float VOLUME_QUANTA_INV = 15f;

    int getGasPointer();
    void setGasPointer(int pointer);

    boolean hasGasPointer();
    void setHasGasPointer(boolean hasPointer);

    boolean isAtmosphere();
    void setIsAtmosphere(boolean isAtmosphere);

    int getOcclusionMask();
    void setOcclusionMask(int mask);

    int getPackedVolume();
    void setPackedVolume(int volume);

    default float getRealVolume() {
        return getPackedVolume() * VOLUME_QUANTA;
    }

    default void setRealVolume(float cubicMeters) {
        setPackedVolume(Math.max(0, Math.min(15, (int) (cubicMeters * VOLUME_QUANTA))));
    }
}
