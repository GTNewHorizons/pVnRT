package pvnrt.rust;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Iterator;

import com.gtnewhorizon.gtnhlib.util.ObjectPooler;
import gnu.trove.procedure.TIntObjectProcedure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import pvnrt.core.data.PrimitiveBuffer;
import pvnrt.rust.VoxelPatchBuffer.VoxelPatchView;

public class VoxelPatchBuffer implements PrimitiveBuffer<VoxelPatchView> {

    private final ObjectPooler<VoxelPatchView> views = new ObjectPooler<>(() -> new VoxelPatchView(true));

    private final IntArrayList data = new IntArrayList();

    private static final int IS_ATMOSPHERE = 0x0000_1000;
    private static final int OCCLUSION_MASK_MASK = 0x000F_E000;
    private static final int OCCLUSION_SHIFT = 13;
    private static final int VOLUME_MASK = 0xF0_0000;
    private static final int VOLUME_SHIFT = 20;

    public void addPatch(int x, int y, int z, boolean isAtmosphere, int occlusionMask, float volume) {
        addPatch(x, y, z, isAtmosphere, occlusionMask, Math.max(0, Math.min(15, (int) (volume * 15))));
    }

    public void addPatch(int x, int y, int z, boolean isAtmosphere, int occlusionMask, int volume) {
        data.add(0);

        try (var patch = get(data.size() - 1)) {
            patch.setX(x);
            patch.setY(y);
            patch.setZ(z);

            patch.setIsAtmosphere(isAtmosphere);
            patch.setOcclusionMask(occlusionMask);
            patch.setPackedVolume(volume);
        }
    }

    @Override
    public void clear() {
        data.clear();
    }

    @Override
    public int size() {
        return data.size();
    }

    @Override
    public VoxelPatchView get(int index) {
        VoxelPatchView view = views.getInstance();

        view.index = index;

        return view;
    }

    @Override
    public void forEachSlow(TIntObjectProcedure<VoxelPatchView> fn) {
        final int len = size();

        for (int i = 0; i < len; i++) {
            VoxelPatchView view = new VoxelPatchView(false);

            view.index = i;

            if (!fn.execute(i, view)) break;
        }
    }

    @Override
    public void forEachFast(TIntObjectProcedure<VoxelPatchView> fn) {
        final int len = size();

        VoxelPatchView view = new VoxelPatchView(false);

        for (int i = 0; i < len; i++) {
            view.index = i;

            if (!fn.execute(i, view)) break;
        }
    }

    @Override
    public Iterator<VoxelPatchView> iteratorSlow() {
        return new Iterator<>() {

            private int i;

            @Override
            public boolean hasNext() {
                return i < size();
            }

            @Override
            public VoxelPatchView next() {
                VoxelPatchView view = new VoxelPatchView(false);
                view.index = i++;
                return view;
            }
        };
    }

    @Override
    public Iterator<VoxelPatchView> iteratorFast() {
        return new Iterator<>() {

            private int i;
            private final VoxelPatchView view = new VoxelPatchView(false);

            @Override
            public boolean hasNext() {
                return i < size();
            }

            @Override
            public VoxelPatchView next() {
                view.index = i++;
                return view;
            }
        };
    }

    @Override
    public ByteBuffer toDirectBuffer() {
        final IntArrayList data = this.data;
        final int size = data.size();

        ByteBuffer buffer = ByteBuffer.allocateDirect(size * 4)
            .order(ByteOrder.nativeOrder());

        for (int i = 0; i < size; i++) {
            buffer.putInt(data.getInt(i));
        }

        buffer.flip();

        return buffer;
    }

    @Override
    public void fromBuffer(ByteBuffer buffer) {
        final int len = buffer.remaining() / 4;

        this.data.size(len);

        for (int i = 0; i < len; i++) {
            this.data.set(i, buffer.getInt());
        }
    }

    public class VoxelPatchView implements AutoCloseable {

        private final boolean pooled;

        private int index;

        public VoxelPatchView(boolean pooled) {
            this.pooled = pooled;
        }

        @Override
        public void close() {
            index = -1;
            if (pooled) views.releaseInstance(this);
        }

        public int getX() {
            return data.getInt(index) & 0xF;
        }

        public int getY() {
            return (data.getInt(index) >> 4) & 0xF;
        }

        public int getZ() {
            return (data.getInt(index) >> 8) & 0xF;
        }

        public void setX(int x) {
            data.set(index, data.getInt(index) & ~0xF | (x & 0xF));
        }

        public void setY(int y) {
            data.set(index, data.getInt(index) & ~0xF0 | ((y & 0xF) << 4));
        }

        public void setZ(int z) {
            data.set(index, data.getInt(index) & ~0xF00 | ((z & 0xF) << 8));
        }

        public boolean isAtmosphere() {
            return (data.getInt(index) & IS_ATMOSPHERE) != 0;
        }

        public void setIsAtmosphere(boolean isAtmosphere) {
            data.set(index, data.getInt(index) & ~IS_ATMOSPHERE | (isAtmosphere ? IS_ATMOSPHERE : 0));
        }

        public int getOcclusionMask() {
            return (data.getInt(index) & OCCLUSION_MASK_MASK) >> OCCLUSION_SHIFT;
        }

        public void setOcclusionMask(int mask) {
            data.set(index, data.getInt(index) & ~OCCLUSION_MASK_MASK | ((mask & 0x7F) << OCCLUSION_SHIFT));
        }

        public int getPackedVolume() {
            return (data.getInt(index) & VOLUME_MASK) >> VOLUME_SHIFT;
        }

        public void setPackedVolume(int volume) {
            data.set(index, data.getInt(index) & ~VOLUME_MASK | ((volume & 0x3F) << VOLUME_SHIFT));
        }
    }
}
