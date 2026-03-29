package pvnrt.gradient;

public interface IGradientBuffer {

    void addGradient(int x, int y, int z, float gx, float gy, float gz);

    IGradientBuffer NOOP = (x, y, z, gx, gy, gz) -> { };
}
