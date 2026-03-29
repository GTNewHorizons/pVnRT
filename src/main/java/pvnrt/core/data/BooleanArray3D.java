package pvnrt.core.data;

import java.util.BitSet;
import java.util.Iterator;

import org.jetbrains.annotations.NotNull;
import org.joml.Vector3i;
import org.joml.Vector3ic;

import com.google.common.collect.AbstractIterator;

public class BooleanArray3D extends BitSet implements Iterable<Vector3ic> {

    public final int spanx, spany, spanz, spanslice;

    public BooleanArray3D(int spanx, int spany, int spanz) {
        this.spanx = spanx;
        this.spany = spany;
        this.spanz = spanz;
        this.spanslice = spanx * spany;
    }

    public BooleanArray3D(int spanx, int spany, int spanz, boolean[] data) {
        this.spanx = spanx;
        this.spany = spany;
        this.spanz = spanz;
        this.spanslice = spanx * spany;

        for (int i = 0; i < data.length; i++) {
            if (data[i]) {
                set(i);
            }
        }
    }

    public boolean contains(int x, int y, int z) {
        return x >= 0 && x < spanx && y >= 0 && y < spany && z >= 0 && z < spanz;
    }

    public void set(int x, int y, int z) {
        set(index(x, y, z));
    }

    public void fill(int x1, int y1, int z1, int x2, int y2, int z2) {
        for (int z = z1; z <= z2; z++) {
            if (z < 0 || z >= spanz) continue;

            for (int y = y1; y <= y2; y++) {
                if (y < 0 || y >= spany) continue;

                for (int x = x1; x <= x2; x++) {
                    if (x < 0 || x >= spanx) continue;

                    set(x, y, z);
                }
            }
        }
    }

    public boolean get(int x1, int y1, int z1, int x2, int y2, int z2) {
        for (int z = z1; z <= z2; z++) {
            if (z < 0 || z >= spanz) continue;

            for (int y = y1; y <= y2; y++) {
                if (y < 0 || y >= spany) continue;

                for (int x = x1; x <= x2; x++) {
                    if (x < 0 || x >= spanx) continue;

                    if (get(x, y, z)) return true;
                }
            }
        }

        return false;
    }

    public void clear(int x, int y, int z) {
        clear(index(x, y, z));
    }

    public boolean get(int x, int y, int z) {
        return get(index(x, y, z));
    }

    public void orShifted(BooleanArray3D src, int dx, int dy, int dz) {
        for (int i = src.nextSetBit(0); i != -1; i = src.nextSetBit(i + 1)) {
            int x = mod(i, src.spanx) + dx;
            int y = mod(div(i, src.spanx), src.spany) + dy;
            int z = div(i, src.spanslice) + dz;
            if (x >= 0 && x < spanx && y >= 0 && y < spany && z >= 0 && z < spanz) {
                this.set(index(x, y, z));
            }
        }
    }

    public void dilate(BooleanArray3D out, int radius) {
        for (int i = this.nextSetBit(0); i != -1; i = this.nextSetBit(i + 1)) {
            int x = mod(i, this.spanx);
            int y = mod(div(i, this.spanx), this.spany);
            int z = div(i, this.spanslice);

            for (int dy = -radius; dy <= radius; dy++) {
                int rXZ = radius - Math.abs(dy);
                for (int dx = -rXZ; dx <= rXZ; dx++) {
                    int rZ = rXZ - Math.abs(dx);
                    for (int dz = -rZ; dz <= rZ; dz++) {

                        int x2 = dx + x + radius;
                        int y2 = dy + y + radius;
                        int z2 = dz + z + radius;

                        if (out.contains(x2, y2, z2)) {
                            out.set(x2, y2, z2);
                        }
                    }
                }
            }
        }

//        for (int dy = -d; dy <= d; dy++) {
//            int rXZ = d - Math.abs(dy);
//            for (int dx = -rXZ; dx <= rXZ; dx++) {
//                int rZ = rXZ - Math.abs(dx);
//                for (int dz = -rZ; dz <= rZ; dz++) {
//                    out.orShifted(this, dx, dy, dz);
//                }
//            }
//        }
    }

    public static int mul(int lhs, int rhs) {
        return switch (rhs) {
            case 2 -> lhs << 1;
            case 4 -> lhs << 2;
            case 8 -> lhs << 3;
            case 16 -> lhs << 4;
            default -> lhs * rhs;
        };
    }

    public static int div(int lhs, int rhs) {
        return switch (rhs) {
            case 2 -> lhs >> 1;
            case 4 -> lhs >> 2;
            case 8 -> lhs >> 3;
            case 16 -> lhs >> 4;
            default -> lhs / rhs;
        };
    }

    public static int mod(int lhs, int rhs) {
        return switch (rhs) {
            case 2 -> lhs & 0b1;
            case 4 -> lhs & 0b11;
            case 8 -> lhs & 0b111;
            case 16 -> lhs & 0b1111;
            default -> lhs % rhs;
        };
    }

    @Override
    public @NotNull Iterator<Vector3ic> iterator() {
        return new AbstractIterator<>() {

            private boolean init = false;
            private int index;
            private final Vector3i pos = new Vector3i();

            @Override
            protected Vector3ic computeNext() {
                if (!init) {
                    init = true;
                    index = BooleanArray3D.this.nextSetBit(0);
                } else {
                    index = BooleanArray3D.this.nextSetBit(index + 1);
                }

                if (index == -1) {
                    this.endOfData();
                    return null;
                }

                pos.set(mod(index, spanx), mod(div(index, spanx), spany), div(index, spanslice));

                return pos;
            }
        };
    }

    private int index(int x, int y, int z) {
        return x + mul(y, spanx) + mul(z, spanslice);
    }

    @Override
    public BooleanArray3D clone() {
        return (BooleanArray3D) super.clone();
    }
}
