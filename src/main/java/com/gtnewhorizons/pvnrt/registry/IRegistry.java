package com.gtnewhorizons.pvnrt.registry;

import java.util.List;

import it.unimi.dsi.fastutil.objects.ObjectIntPair;

public interface IRegistry<T extends Registrable> extends Registrable {

    <T2 extends T> IRegistryKey<T2> register(ObjectName name, T2 object);

    List<ObjectIntPair<ObjectName>> getIds();
    void updateIds();

    T get(ObjectName name);
    IRegistryKey<T> getKey(ObjectName name);
    T get(int id);

}
