package com.gtnewhorizons.pvnrt.registry;


public interface IRegistryKey<T extends Registrable> {

    ObjectName getKey();

    int getId();
    void setId(int id);

    T getObject();
}
