package pvnrt.core.data;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.function.Function;

/// A simple version of the [SparseSet] that does not track generation info. This is useful for when you need to
/// truncate the size of the returned index.
public class SimpleSparseSet<T> {

    private final BitSet freeIndices = new BitSet();

    private final ArrayList<T> data = new ArrayList<>();

    public void clear() {
        data.clear();
        freeIndices.clear();
    }

    public int insert(T value) {
        int index = freeIndices.length() - 1;

        if (index < 0) {
            index = data.size();

            data.add(value);
        } else {
            freeIndices.clear(index);

            data.set(index, value);
        }

        return index;
    }

    public T get(int index) {
        if (index < 0 || index >= data.size()) return null;

        return data.get(index);
    }

    public T set(int index, T value) {
        if (index < 0 || index >= data.size()) return null;

        return data.set(index, value);
    }

    public T remove(int index) {
        if (index < 0 || index >= data.size()) return null;

        T old = data.set(index, null);

        freeIndices.set(index);

        return old;
    }

    public SimpleSparseSet<T> clone(Function<T, T> inner) {
        SimpleSparseSet<T> clone = new SimpleSparseSet<>();

        clone.freeIndices.or(this.freeIndices);

        final int len = data.size();

        for (int i = 0; i < len; i++) {
            T t = this.data.get(i);
            clone.data.add(t == null ? null : inner.apply(t));
        }

        return clone;
    }
}
