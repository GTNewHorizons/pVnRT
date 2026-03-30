package pvnrt.core.data;

public class ByteArray3D {

    public final int spanx, spany, spanz, spanslice;

    public final byte[] data;

    public ByteArray3D(int spanx, int spany, int spanz) {
        this.spanx = spanx;
        this.spany = spany;
        this.spanz = spanz;
        this.spanslice = spanx * spany;
        this.data = new byte[spanx * spany * spanz];
    }

    public interface ComputeFn {
        byte get(int x, int y, int z);
    }

    public ByteArray3D(int spanx, int spany, int spanz, ComputeFn fn) {
        this.spanx = spanx;
        this.spany = spany;
        this.spanz = spanz;
        this.spanslice = spanx * spany;
        this.data = new byte[spanx * spany * spanz];

        for (int z = 0; z < spanz; z++) {
            for (int y = 0; y < spany; y++) {
                for (int x = 0; x < spanx; x++) {
                    set(x, y, z, fn.get(x, y, z));
                }
            }
        }
    }

    public boolean contains(int x, int y, int z) {
        return x >= 0 && x < spanx && y >= 0 && y < spany && z >= 0 && z < spanz;
    }

    public void set(int x, int y, int z, byte value) {
        data[index(x, y, z)] = value;
    }

    public byte get(int x, int y, int z) {
        return data[index(x, y, z)];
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

    private int index(int x, int y, int z) {
        if (!contains(x, y, z)) throw new IllegalArgumentException("Out of bounds: " + x + "," + y + "," + z);

        return x + mul(y, spanx) + mul(z, spanslice);
    }
}
