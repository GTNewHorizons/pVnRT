package pvnrt.core.data;

import java.nio.ByteBuffer;
import java.util.Iterator;

import gnu.trove.procedure.TIntObjectProcedure;

public interface PrimitiveBuffer<View extends AutoCloseable> {

    /// Fills this buffer with default values, but does not change its size.
    void clear();

    int size();

    /// Allocates a new [View], points it to the backing buffer, and returns it. The [View] may come from an internal object pool and should be released after ([AutoCloseable#close()]).
    View get(int index);

    /// Scans over this buffer and calls the function once per stored object. Each [View] is a new object.
    void forEachSlow(TIntObjectProcedure<View> fn);

    /// Scans over this buffer and calls the function once per stored object. The [View] is one object that is suitably mutated.
    void forEachFast(TIntObjectProcedure<View> fn);

    /// Iterates over all contained objects. Allocates a new [View] for each object.
    Iterator<View> iteratorSlow();

    /// Iterates over all contained objects. The [View] is one object that is suitably mutated.
    Iterator<View> iteratorFast();

    /// Converts this buffer to a direct memory buffer, for use with JNI.
    ByteBuffer toDirectBuffer();

    /// Loads this buffer with data from a memory buffer, which is typically provided by JNI. The buffer may not be direct.
    /// May throw an [IllegalArgumentException] if the buffer is the incorrect size, if this buffer is fixed length.
    /// This buffer should resize itself accordingly (to match the direct buffer) if possible.
    void fromBuffer(ByteBuffer buffer);
}
