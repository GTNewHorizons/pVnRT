package pvnrt.gradient;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Iterator;

import gnu.trove.procedure.TIntObjectProcedure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import pvnrt.core.data.PrimitiveBuffer;
import pvnrt.gradient.GradientBuffer.GradientView;
import pvnrt.networking.PVNRTPacketBuffer;

public class GradientBuffer implements PrimitiveBuffer<GradientView>, IGradientBuffer {

    private final ArrayDeque<GradientView> pool = new ArrayDeque<>(4);
    private final IntArrayList data = new IntArrayList();

    private static int clamp(float v, float scale, int lo, int hi) {
        return Math.max(lo, Math.min(hi, (int) (v * scale)));
    }

    public void encode(PVNRTPacketBuffer buffer) {
        int[] dataArray = data.toIntArray();

        buffer.writeVarInt(dataArray.length);

        for (int i : dataArray) {
            buffer.writeInt(i);
        }
    }

    public void decode(PVNRTPacketBuffer buffer) {
        this.data.clear();

        int[] array = new int[buffer.readVarInt()];

        final int len = array.length;

        for (int i = 0; i < len; i++) {
            array[i] = buffer.readInt();
        }

        data.addAll(IntArrayList.wrap(array));
    }

    @Override
    public void addGradient(int x, int y, int z, float gx, float gy, float gz) {
        int gxi = clamp(gx, 8, -15, 15) + 15;
        int gyi = clamp(gy, 8, -15, 15) + 15;
        int gzi = clamp(gz, 8, -15, 15) + 15;

        data.add((x & 0xF) | ((y & 0xF) << 4) | ((z & 0xF) << 8) | ((gxi & 31) << 12) | ((gyi & 31) << 17) | ((gzi & 31) << 22));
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
    public GradientView get(int index) {
        GradientView view;

        if (pool.isEmpty()) {
            view = new GradientView(pool, data);
        } else {
            view = pool.pop();
        }

        view.index = index;

        return view;
    }

    @Override
    public void forEachSlow(TIntObjectProcedure<GradientView> fn) {
        for (int i = 0; i < data.size(); i++) {
            GradientView handle = new GradientView(null, this.data);

            handle.index = i;

            if (!fn.execute(i, handle)) break;
        }
    }

    @Override
    public void forEachFast(TIntObjectProcedure<GradientView> fn) {
        GradientView handle = new GradientView(null, this.data);

        for (int i = 0; i < data.size(); i++) {
            handle.index = i;

            if (!fn.execute(i, handle)) break;
        }
    }

    @Override
    public Iterator<GradientView> iteratorSlow() {
        return new Iterator<>() {

            private int i;

            @Override
            public boolean hasNext() {
                return i < data.size();
            }

            @Override
            public GradientView next() {
                GradientView handle = new GradientView(null, data);
                handle.index = i++;
                return handle;
            }
        };
    }

    @Override
    public Iterator<GradientView> iteratorFast() {
        return new Iterator<>() {

            private int i;
            private final GradientView handle = new GradientView(null, data);

            @Override
            public boolean hasNext() {
                return i < data.size();
            }

            @Override
            public GradientView next() {
                handle.index = i++;
                return handle;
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

    public static class GradientView implements AutoCloseable {

        private final ArrayDeque<GradientView> pool;
        private final IntArrayList data;
        private int index;

        /*
        Layout

        - Bits 22-26: Z gradient (0-31, normalized & clamped from -2f to +2f)
        - Bits 17-21: Y gradient (0-31, normalized & clamped from -2f to +2f)
        - Bits 12-16: X gradient (0-31, normalized & clamped from -2f to +2f)
        - Bits 8-11: Z position (0-15)
        - Bits 4-7: Y position (0-15)
        - Bits 0-3: X position (0-15)
         */

        public GradientView(ArrayDeque<GradientView> pool, IntArrayList data) {
            this.pool = pool;
            this.data = data;
        }

        @Override
        public void close() {
            this.index = -1;
            if (pool != null) pool.add(this);
        }

        public int x() {
            return data.getInt(index) & 0xF;
        }

        public int y() {
            return (data.getInt(index) >> 4) & 0xF;
        }

        public int z() {
            return (data.getInt(index) >> 8) & 0xF;
        }

        public float gx() {
            int value = (data.getInt(index) >> 12) & 31;

            return (value - 15) * 0.125f;
        }

        public float gy() {
            int value = (data.getInt(index) >> 17) & 31;

            return (value - 15) * 0.125f;
        }

        public float gz() {
            int value = (data.getInt(index) >> 22) & 31;

            return (value - 15) * 0.125f;
        }
    }
}
