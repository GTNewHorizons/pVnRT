package pvnrt.rust;

import java.nio.ByteBuffer;
import java.util.Iterator;

import com.gtnewhorizon.gtnhlib.util.ObjectPooler;
import gnu.trove.procedure.TIntObjectProcedure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import pvnrt.core.data.PrimitiveBuffer;
import pvnrt.gas.GasRegistry;
import pvnrt.rust.VoxelPatchBuffer.VoxelPatchView;

public class VoxelPatchBuffer implements PrimitiveBuffer<VoxelPatchView> {

    private final ObjectPooler<VoxelPatchView> views = new ObjectPooler<>(() -> new VoxelPatchView(true));

    private final IntArrayList data = new IntArrayList();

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

        // TODO: add the methods whenever I need them
    }
}
