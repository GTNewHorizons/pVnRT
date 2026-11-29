package com.gtnewhorizons.pvnrt.registry;

/// Something that can be registered into an [IRegistry].
public interface Registrable {

    IRegistryKey<?> getRegistryKey();

}
