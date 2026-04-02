package pvnrt.rust;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Iterator;

import com.gtnewhorizon.gtnhlib.util.ObjectPooler;
import gnu.trove.procedure.TIntObjectProcedure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import pvnrt.core.data.PrimitiveBuffer;
import pvnrt.gas.GasRegistry;
import pvnrt.rust.GasDataBuffer.GasDataView;

public class GasDataBuffer implements PrimitiveBuffer<GasDataView> {

    private final ObjectPooler<GasDataView> views = new ObjectPooler<>(() -> new GasDataView(true));

    private final IntArrayList data = new IntArrayList();

    public static GasDataBuffer fromGasRegistry() {
        GasDataBuffer buffer = new GasDataBuffer();

        GasRegistry.GASSES.values().forEach(gas -> {
            buffer.addGas(gas.getNumericId(), gas.getMolarWeight(), gas.getSpecificHeatCapacity());
        });

        return buffer;
    }

    public void addGas(int gasId, float molarWeight, float shc) {
        data.add(gasId);
        data.add(Float.floatToIntBits(molarWeight));
        data.add(Float.floatToIntBits(shc));
    }

    @Override
    public void clear() {
        data.clear();
    }

    @Override
    public int size() {
        return data.size() / 3;
    }

    @Override
    public GasDataView get(int index) {
        GasDataView view = views.getInstance();

        view.index = index;

        return view;
    }

    @Override
    public void forEachSlow(TIntObjectProcedure<GasDataView> fn) {
        final int len = size();

        for (int i = 0; i < len; i++) {
            GasDataView view = new GasDataView(false);

            view.index = i;

            if (!fn.execute(i, view)) break;
        }
    }

    @Override
    public void forEachFast(TIntObjectProcedure<GasDataView> fn) {
        final int len = size();

        GasDataView view = new GasDataView(false);

        for (int i = 0; i < len; i++) {
            view.index = i;

            if (!fn.execute(i, view)) break;
        }
    }

    @Override
    public Iterator<GasDataView> iteratorSlow() {
        return new Iterator<>() {

            private int i;

            @Override
            public boolean hasNext() {
                return i < size();
            }

            @Override
            public GasDataView next() {
                GasDataView view = new GasDataView(false);
                view.index = i++;
                return view;
            }
        };
    }

    @Override
    public Iterator<GasDataView> iteratorFast() {
        return new Iterator<>() {

            private int i;
            private final GasDataView view = new GasDataView(false);

            @Override
            public boolean hasNext() {
                return i < size();
            }

            @Override
            public GasDataView next() {
                view.index = i++;
                return view;
            }
        };
    }

    @Override
    public ByteBuffer toDirectBuffer() {
        final IntArrayList data = this.data;
        final int size = data.size();

        ByteBuffer buffer = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder());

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

    public class GasDataView implements AutoCloseable {

        private final boolean pooled;

        private int index;

        public GasDataView(boolean pooled) {
            this.pooled = pooled;
        }

        @Override
        public void close() {
            index = -1;
            if (pooled) views.releaseInstance(this);
        }

        public int getGasId() {
            return data.getInt(index * 3);
        }

        public float getMolarWeight() {
            return Float.intBitsToFloat(data.getInt(index * 3 + 1));
        }

        public float getSpecificHeatCapacity() {
            return Float.intBitsToFloat(data.getInt(index * 3 + 2));
        }

        public void setGasId(int id) {
            data.set(index * 3, id);
        }

        public void setMolarWeight(float weight) {
            data.set(index * 3 + 1, Float.floatToIntBits(weight));
        }

        public void setSpecificHeatCapacity(float shc) {
            data.set(index * 3 + 2, Float.floatToIntBits(shc));
        }
    }
}
