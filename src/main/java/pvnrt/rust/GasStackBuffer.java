package pvnrt.rust;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Iterator;
import java.util.List;

import com.gtnewhorizon.gtnhlib.util.ObjectPooler;
import gnu.trove.procedure.TIntObjectProcedure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import pvnrt.core.data.PrimitiveBuffer;
import pvnrt.gas.FixedGasList;
import pvnrt.gas.GasList;
import pvnrt.gas.GasRegistry;
import pvnrt.gas.GasStack;
import pvnrt.gas.IGasList;
import pvnrt.rust.GasStackBuffer.GasStackView;

public class GasStackBuffer implements PrimitiveBuffer<GasStackView> {

    private final ObjectPooler<GasStackView> views = new ObjectPooler<>(() -> new GasStackView(true));

    private final IntArrayList data = new IntArrayList();

    public GasStackBuffer() {
        data.size(1);
    }

    public static GasStackBuffer fromGasList(IGasList list) {
        GasStackBuffer buffer = new GasStackBuffer();

        buffer.setEnergy(list.getEnergy());

        if (list instanceof GasList list2) {
            List<GasStack> gasses = list2.gasses;

            final int len = gasses.size();

            for (int i = 0; i < len; i++) {
                var stack = gasses.get(i);

                buffer.addGasStack(stack.gas.getNumericId(), stack.amount);
            }
        } else if (list instanceof FixedGasList list2) {
            List<GasStack> gasses = list2.base.gasses;

            final int len = gasses.size();

            for (int i = 0; i < len; i++) {
                var stack = gasses.get(i);

                buffer.addGasStack(stack.gas.getNumericId(), stack.amount);
            }
        } else {
            for (var stack : list) {
                buffer.addGasStack(stack.gas.getNumericId(), stack.amount);
            }
        }

        return buffer;
    }

    public GasList toGasList() {
        GasList list = new GasList();

        list.addEnergy(this.getEnergy());

        forEachFast((i, view) -> {
            list.add(GasRegistry.getGas(view.getGasId()), view.getAmount(), 0);

            return true;
        });

        return list;
    }

    public void addGasStack(int gasId, float amount) {
        data.add(gasId);
        data.add(Float.floatToIntBits(amount));
    }

    public float getEnergy() {
        return Float.intBitsToFloat(data.getInt(0));
    }

    public void setEnergy(float energy) {
        data.set(0, Float.floatToIntBits(energy));
    }

    @Override
    public void clear() {
        data.size(1);
        setEnergy(0);
    }

    @Override
    public int size() {
        return (data.size() - 1) / 2;
    }

    @Override
    public GasStackView get(int index) {
        GasStackView view = views.getInstance();

        view.index = index;

        return view;
    }

    @Override
    public void forEachSlow(TIntObjectProcedure<GasStackView> fn) {
        final int len = size();

        for (int i = 0; i < len; i++) {
            GasStackView view = new GasStackView(false);

            view.index = i;

            if (!fn.execute(i, view)) break;
        }
    }

    @Override
    public void forEachFast(TIntObjectProcedure<GasStackView> fn) {
        final int len = size();

        GasStackView view = new GasStackView(false);

        for (int i = 0; i < len; i++) {
            view.index = i;

            if (!fn.execute(i, view)) break;
        }
    }

    @Override
    public Iterator<GasStackView> iteratorSlow() {
        return new Iterator<>() {

            private int i;

            @Override
            public boolean hasNext() {
                return i < (data.size() - 1) / 2;
            }

            @Override
            public GasStackView next() {
                GasStackView view = new GasStackView(false);
                view.index = i++;
                return view;
            }
        };
    }

    @Override
    public Iterator<GasStackView> iteratorFast() {
        return new Iterator<>() {

            private int i;
            private final GasStackView view = new GasStackView(false);

            @Override
            public boolean hasNext() {
                return i < (data.size() - 1) / 2;
            }

            @Override
            public GasStackView next() {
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

    public class GasStackView implements AutoCloseable {

        private final boolean pooled;

        private int index;

        public GasStackView(boolean pooled) {
            this.pooled = pooled;
        }

        @Override
        public void close() {
            index = -1;
            if (pooled) views.releaseInstance(this);
        }

        public int getGasId() {
            return data.getInt(index * 2 + 1);
        }

        public float getAmount() {
            return Float.intBitsToFloat(data.getInt(index * 2 + 1 + 1));
        }

        public void setGasId(int id) {
            data.set(index * 2 + 1, id);
        }

        public void setAmount(float amount) {
            data.set(index * 2 + 1 + 1, Float.floatToIntBits(amount));
        }
    }
}
