package pvnrt.rust;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Paths;

import pvnrt.gas.FixedGasList;
import pvnrt.gas.GasList;
import pvnrt.gas.IGasList;
import pvnrt.gradient.GradientBuffer;

public class NativeGasSimulator implements AutoCloseable {

    private final DataOutputStream out;

    private long daemon;

    public NativeGasSimulator(FixedGasList atmosphere) {
        ByteBuffer gasBuffer = GasDataBuffer.fromGasRegistry()
            .toDirectBuffer();
        ByteBuffer atmoBuffer = GasStackBuffer.fromGasList(atmosphere)
            .toDirectBuffer();

        daemon = init(gasBuffer, atmoBuffer);
//        try {
//            out = new DataOutputStream(Files.newOutputStream(
//                Paths.get("ebs_patch_dump.bin"),
//                StandardOpenOption.CREATE,
//                StandardOpenOption.TRUNCATE_EXISTING,
//                StandardOpenOption.WRITE));
//        } catch (IOException e) {
//            throw new RuntimeException(e);
//        }
        out = null;
    }

    public static void init() {
        System.load(Paths.get("..", "..", "gas-sim", "target", "release", "libgas_sim.so")
            .toAbsolutePath()
            .normalize()
            .toString());
    }

    @Override
    public void close() {
        if (daemon != 0) {
            free(daemon);
            daemon = 0;
//            try {
//                out.close();
//            } catch (IOException e) {
//                throw new RuntimeException(e);
//            }
        }
    }

    public long addEBS(int x, int y, int z) {
        return add_ebs(daemon, x, y, z);
    }

    public void patchEBS(long ebs, VoxelPatchBuffer patches, GradientBuffer gradients, int x, int y, int z) {
//        if (patches.size() == 4096) {
//            dumpPatchCall(x, y, z, patches);
//        }

        byte[] gradientData = patch_ebs(daemon, ebs, patches.toDirectBuffer(), gradients != null);

        if (gradients == null) return;

        gradients.fromBuffer(ByteBuffer.wrap(gradientData)
            .order(ByteOrder.nativeOrder()));
    }

    private void dumpPatchCall(int x, int y, int z, VoxelPatchBuffer patches) {
        try {
            ByteBuffer buf = patches.toDirectBuffer();

            out.writeInt(x);
            out.writeInt(y);
            out.writeInt(z);

            int count = buf.remaining() / 4;
            out.writeInt(count);

            byte[] bytes = new byte[buf.remaining()];
            buf.get(bytes);
            out.write(bytes);
        } catch (IOException e) {
            System.err.println("[pVnRT] Failed to dump patchEBS call: " + e.getMessage());
        }
    }

    public void tickEBS(long ebs, GradientBuffer gradients) {
        byte[] gradientData = tick_ebs(daemon, ebs, gradients != null);

        if (gradients == null) return;

        gradients.fromBuffer(ByteBuffer.wrap(gradientData)
            .order(ByteOrder.nativeOrder()));
    }

    public String getVoxelStatus(int x, int y, int z) {
        return get_voxel_status(daemon, x, y, z);
    }

    public GasList getVoxelContents(int x, int y, int z) {
        byte[] gasData = get_voxel_contents(daemon, x, y, z);

        if (gasData == null) return null;

        GasStackBuffer buffer = new GasStackBuffer();

        buffer.fromBuffer(ByteBuffer.wrap(gasData)
            .order(ByteOrder.nativeOrder()));

        return buffer.toGasList();
    }

    public void addGas(int x, int y, int z, IGasList gas) {
        add_gas(
            daemon,
            x,
            y,
            z,
            GasStackBuffer.fromGasList(gas)
                .toDirectBuffer());
    }

    public Voxel getVoxelInfo(int x, int y, int z) {
        return new Voxel(get_voxel(daemon, x, y, z));
    }

    public float mixGasses(int x1, int y1, int z1, int x2, int y2, int z2, float pressureBias, boolean checkValve) {
        return mix_gas(daemon, x1, y1, z1, x2, y2, z2, pressureBias, checkValve);
    }

    public byte[] saveEBS(long ebs) {
        return save_ebs(daemon, ebs);
    }

    public void loadEBS(long ebs, byte[] data) {
        load_ebs(daemon, ebs, data);
    }

    private static native long init(ByteBuffer gasInfo, ByteBuffer atmoBuffer);

    private static native void free(long world);

    private static native long add_ebs(long world, int x, int y, int z);

    private static native byte[] patch_ebs(long world, long ebs, ByteBuffer patches, boolean trackGradients);

    private static native byte[] tick_ebs(long world, long ebs, boolean trackGradients);

    private static native String get_voxel_status(long world, int x, int y, int z);

    private static native byte[] get_voxel_contents(long world, int x, int y, int z);

    private static native void add_gas(long world, int x, int y, int z, ByteBuffer gas);

    private static native int get_voxel(long world, int x, int y, int z);

    private static native float mix_gas(long world, int x1, int y1, int z1, int x2, int y2, int z2, float pressureBias,
        boolean checkValve);

    private static native byte[] save_ebs(long world, long ebs);

    private static native void load_ebs(long world, long ebs, byte[] data);
}
