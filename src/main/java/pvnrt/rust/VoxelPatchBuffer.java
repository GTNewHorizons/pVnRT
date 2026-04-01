package pvnrt.rust;

import java.nio.ByteBuffer;
import java.util.Iterator;

import com.gtnewhorizon.gtnhlib.util.ObjectPooler;
import gnu.trove.procedure.TIntObjectProcedure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import pvnrt.core.data.PrimitiveBuffer;
import pvnrt.rust.VoxelPatchBuffer.VoxelPatchView;

public class VoxelPatchBuffer implements PrimitiveBuffer<VoxelPatchView> {

    private final ObjectPooler<VoxelPatchView> views = new ObjectPooler<>(() -> new VoxelPatchView(true));

    private final IntArrayList data = new IntArrayList();

    public void addPatch(int x, int y, int z, boolean isAtmosphere, int occlusionMask, float volume) {
        addPatch(x, y, z, isAtmosphere, occlusionMask, Math.max(0, Math.min(15, (int) (volume * 15))));
    }

    public void addPatch(int x, int y, int z, boolean isAtmosphere, int occlusionMask, int volume) {
        data.add(
            (x & 0xF) |
            ((y & 0xF) << 4) |
            ((z & 0xF) << 8) |
            (isAtmosphere ? 0b1 << 13 : 0) |
            (occlusionMask & 0b11_1111 << 14) |
            (volume & 0xF << 21));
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

        ByteBuffer buffer = ByteBuffer.allocateDirect(size * 4);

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

    public class VoxelPatchView implements AutoCloseable, VoxelLike {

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

        @Override
        public int getGasPointer() {
            return data.getInt(index) & GAS_POINTER_MASK;
        }

        @Override
        public void setGasPointer(int pointer) {
            data.set(index, data.getInt(index) & ~GAS_POINTER_MASK | (pointer & GAS_POINTER_MASK));
        }

        @Override
        public boolean hasGasPointer() {
            return (data.getInt(index) & GAS_POINTER_PRESENCE) != 0;
        }

        @Override
        public void setHasGasPointer(boolean hasPointer) {
            data.set(index, data.getInt(index) & ~GAS_POINTER_PRESENCE | (hasPointer ? GAS_POINTER_PRESENCE : 0));
        }

        @Override
        public boolean isAtmosphere() {
            return (data.getInt(index) & IS_ATMOSPHERE) != 0;
        }

        @Override
        public void setIsAtmosphere(boolean isAtmosphere) {
            data.set(index, data.getInt(index) & ~IS_ATMOSPHERE | (isAtmosphere ? IS_ATMOSPHERE : 0));
        }

        @Override
        public int getOcclusionMask() {
            return (data.getInt(index) & OCCLUSION_MASK_MASK) >> OCCLUSION_SHIFT;
        }

        @Override
        public void setOcclusionMask(int mask) {
            data.set(index, data.getInt(index) & ~OCCLUSION_MASK_MASK | ((mask << OCCLUSION_SHIFT) & OCCLUSION_MASK_MASK));
        }

        @Override
        public int getPackedVolume() {
            return (data.getInt(index) & VOLUME_MASK) >> VOLUME_SHIFT;
        }

        @Override
        public void setPackedVolume(int volume) {
            data.set(index, data.getInt(index) & ~VOLUME_MASK | ((volume << VOLUME_SHIFT) & VOLUME_MASK));
        }
    }
}
