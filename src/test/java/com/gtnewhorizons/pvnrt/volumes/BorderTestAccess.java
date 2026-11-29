package com.gtnewhorizons.pvnrt.volumes;

/// Lets tests in other packages run the package-private parts of a tick.
public final class BorderTestAccess {

    private BorderTestAccess() { }

    /// Returns something that ticks `network` once per call. Reuse it for every tick of the same network.
    public static Runnable ticker(GasNetwork network) {
        NetworkTick tick = new NetworkTick();

        return () -> tick.run(network, null);
    }
}
