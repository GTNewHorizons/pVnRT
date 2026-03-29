package pvnrt.gas;

import java.util.concurrent.TimeUnit;

import net.minecraft.util.ResourceLocation;

import org.openjdk.jmh.annotations.*;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
public class GasListMixBenchmark {

    private static final float VOLUME = 1.0f;

    // Match the values in PVNRT.java
    private static final IGas N2 = new StandardGas(new ResourceLocation("pvnrt", "nitrogen"), 28.0f, 1.040f);
    private static final IGas O2 = new StandardGas(new ResourceLocation("pvnrt", "oxygen"),   32.0f, 0.919f);

    // n = pV/RT ≈ 101325 / (8.314 * 293) ≈ 41.6 mol in 1 m³ at standard conditions
    private static final float N_STANDARD = 41.6f;
    private static final float T_STANDARD = 293f;

    private static GasList makeAir(float pressureMultiplier) {
        float n = N_STANDARD * pressureMultiplier;
        GasList list = new GasList();
        list.addAt(N2, n * 0.78f, T_STANDARD);
        list.addAt(O2, n * 0.22f, T_STANDARD);
        return list;
    }

    private static GasList makeSingleSpecies(float pressureMultiplier) {
        GasList list = new GasList();
        list.addAt(N2, N_STANDARD * pressureMultiplier, T_STANDARD);
        return list;
    }

    // --- Unequal pressure (active transfer) ---
    // Level.Invocation is required: mix mutates both lists, so each call needs a fresh starting state.
    // This adds setup overhead (~100 ns); absolute timings will be inflated, but relative comparisons
    // between these benchmarks remain meaningful.

    @State(Scope.Thread)
    public static class UnequalTwoSpecies {
        GasList a, b;

        @Setup(Level.Invocation)
        public void setup() {
            a = makeAir(2.0f); // 2× standard pressure
            b = makeAir(1.0f); // 1× standard pressure
        }
    }

    @State(Scope.Thread)
    public static class UnequalSingleSpecies {
        GasList a, b;

        @Setup(Level.Invocation)
        public void setup() {
            a = makeSingleSpecies(2.0f);
            b = makeSingleSpecies(1.0f);
        }
    }

    @State(Scope.Thread)
    public static class UnequalVsFixed {
        GasList a;
        FixedGasList fixed;

        @Setup(Level.Invocation)
        public void setup() {
            a     = makeAir(2.0f);
            fixed = new FixedGasList(makeAir(1.0f));
        }
    }

    // --- Equal pressure (equilibrium / no-transfer path) ---
    // State never changes after transfer is zero, so Level.Trial is sufficient.

    @State(Scope.Thread)
    public static class EqualTwoSpecies {
        GasList a, b;

        @Setup(Level.Trial)
        public void setup() {
            a = makeAir(1.0f);
            b = makeAir(1.0f);
        }
    }

    // --- Benchmarks ---

    /// Two-species mixture (N₂ + O₂) with a 2:1 pressure ratio — the typical voxel-to-voxel transfer.
    @Benchmark
    public float twoSpecies_unequalPressure(UnequalTwoSpecies s) {
        return s.a.mix(s.b, VOLUME, VOLUME);
    }

    /// Single gas species with a 2:1 pressure ratio — isolates the per-species loop cost.
    @Benchmark
    public float singleSpecies_unequalPressure(UnequalSingleSpecies s) {
        return s.a.mix(s.b, VOLUME, VOLUME);
    }

    /// Two-species voxel pushing into a FixedGasList (atmosphere boundary).
    @Benchmark
    public float twoSpecies_vsFixedList(UnequalVsFixed s) {
        return s.a.mix(s.fixed, VOLUME, VOLUME);
    }

    /// Both voxels at equal pressure — measures the overhead of the pressure check and early return.
    @Benchmark
    public float twoSpecies_equalPressure(EqualTwoSpecies s) {
        return s.a.mix(s.b, VOLUME, VOLUME);
    }
}