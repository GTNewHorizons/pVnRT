package pvnrt.core.data;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.function.Predicate;

import gnu.trove.list.array.TShortArrayList;

/// A sparse set that's useful for quickly adding, accessing, and removing items. This does not preserve order.
public class SparseSet<T> {

    private final BitSet freeIndices = new BitSet();

    private final TShortArrayList generations = new TShortArrayList();
    private final ArrayList<T> data = new ArrayList<>();

    private short nextGeneration;
    private int contained;

    public long insert(T value) {
        final short gen = nextGeneration++;

        int index = freeIndices.length() - 1;

        if (index < 0) {
            index = data.size();

            generations.add(gen);
            data.add(value);
        } else {
            freeIndices.clear(index);

            generations.set(index, gen);
            data.set(index, value);
        }

        contained++;

        return ((long) gen << 32) | (long) index;
    }

    public T get(long handle) {
        final int index = (int) handle;
        final short generation = (short) (handle >> 32);

        if (index < 0 || index >= generations.size()) return null;
        if (generations.get(index) != generation) return null;

        return data.get(index);
    }

    public T remove(long handle) {
        int index = (int) handle;
        short generation = (short) (handle >> 32);

        if (index < 0 || index >= generations.size()) return null;
        if (generations.get(index) != generation) return null;

        T old = data.set(index, null);

        freeIndices.set(index);
        contained--;

        return old;
    }

    public void removeIf(Predicate<T> fn) {
        final ArrayList<T> ts = this.data;

        for (int i = 0, tsSize = ts.size(); i < tsSize; i++) {
            T value = ts.get(i);

            if (value == null) continue;

            if (fn.test(value)) {
                this.data.set(i, null);
                this.freeIndices.set(i);
                contained--;
            }
        }
    }

    public boolean isEmpty() {
        return contained <= 0;
    }

    public int size() {
        return contained;
    }
}
