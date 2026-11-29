package com.gtnewhorizons.pvnrt.registry;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

@Getter
@ToString
public class KeyImpl<T extends Registrable> implements IRegistryKey<T> {

    private final ObjectName key;

    @Setter
    private int id;
    private final T object;

    public KeyImpl(ObjectName key, int id, T object) {
        this.key = key;
        this.id = id;
        this.object = object;
    }

    @Override
    public final boolean equals(Object o) {
        if (!(o instanceof KeyImpl<?> key1)) return false;

        return key.equals(key1.key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }
}
