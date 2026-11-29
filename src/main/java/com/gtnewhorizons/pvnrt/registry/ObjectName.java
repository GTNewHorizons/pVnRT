package com.gtnewhorizons.pvnrt.registry;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public record ObjectName(String domain, String path) {

    /// Parses the `domain:path` form [#toString] writes. Returns null if `name` has no colon.
    @Contract(pure = true)
    public static @Nullable ObjectName parse(@NotNull String name) {
        int colon = name.indexOf(':');

        if (colon < 0) return null;

        return new ObjectName(name.substring(0, colon), name.substring(colon + 1));
    }

    @Override
    public @NotNull String toString() {
        return domain + ":" + path;
    }
}
