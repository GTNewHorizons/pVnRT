package pvnrt.rust;

import java.nio.ByteBuffer;
import java.nio.file.Paths;
import java.util.List;

import pvnrt.gas.FixedGasList;
import pvnrt.gas.IGas;
import pvnrt.gradient.GradientBuffer;

public class NativeGasSimulator implements AutoCloseable {

    private long daemon;

    public NativeGasSimulator(List<IGas> gasses, FixedGasList atmosphere) {
        ByteBuffer gasBuffer = GasDataBuffer.fromGasRegistry().toDirectBuffer();
        ByteBuffer atmoBuffer = GasStackBuffer.fromGasList(atmosphere).toDirectBuffer();

        daemon = init(gasBuffer, atmoBuffer);
    }

    public static void init() {
        System.load(Paths.get("..", "..", "gas-sim", "target", "debug", "libgas_sim.so").toAbsolutePath().normalize().toString());
    }

    @Override
    public void close() {
        if (daemon != 0) {
            free(daemon);
            daemon = 0;
        }
    }

    public void addEBS(int x, int y, int z) {
        add_ebs(daemon, x, y, z);
    }

    public void patchEBS(int x, int y, int z, VoxelPatchBuffer patches, GradientBuffer gradients) {
        byte[] gradientData = patch_ebs(daemon, x, y, z, patches.toDirectBuffer(), gradients != null);

        if (gradients == null) return;

        gradients.fromBuffer(ByteBuffer.wrap(gradientData));
    }

    public void tickEBS(int x, int y, int z, GradientBuffer gradients) {
        byte[] gradientData = tick_ebs(daemon, x, y, z, gradients != null);

        if (gradients == null) return;

        gradients.fromBuffer(ByteBuffer.wrap(gradientData));
    }

    private static native long init(ByteBuffer gasInfo, ByteBuffer atmoBuffer);
    private static native void free(long world);
    private static native void add_ebs(long world, int x, int y, int z);
    private static native byte[] patch_ebs(long world, int x, int y, int z, ByteBuffer patches, boolean trackGradients);
    private static native byte[] tick_ebs(long world, int x, int y, int z, boolean trackGradients);
}
