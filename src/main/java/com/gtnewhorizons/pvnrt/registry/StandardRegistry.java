package com.gtnewhorizons.pvnrt.registry;

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIntPair;

public class StandardRegistry<T extends Registrable> implements IRegistry<T> {

    @SuppressWarnings("rawtypes")
    protected IRegistryKey<IRegistry> registryKey;
    protected final Logger logger;
    protected final ObjectName registryName;

    protected final Object2ObjectLinkedOpenHashMap<ObjectName, KeyImpl<T>> objects = new Object2ObjectLinkedOpenHashMap<>();
    protected final Int2ObjectOpenHashMap<IRegistryKey<T>> byId = new Int2ObjectOpenHashMap<>();

    protected int nextId = 0;

    protected StandardRegistry(ObjectName registryName) {
        this.logger = LogManager.getLogger("registry|" + registryName);
        this.registryName = registryName;
    }

    protected void register() {
        this.registryKey = RegistryRegistry.INSTANCE.register(registryName, this);
    }

    @Override
    public IRegistryKey<?> getRegistryKey() {
        return registryKey;
    }

    @Override
    public <T2 extends T> IRegistryKey<T2> register(ObjectName name, T2 object) {
        KeyImpl<T2> key = new KeyImpl<>(name, nextId++, object);

        //noinspection unchecked
        objects.put(name, (KeyImpl<T>) key);
        //noinspection unchecked
        byId.put(key.getId(), (IRegistryKey<T>) key);

        return key;
    }

    @Override
    public List<ObjectIntPair<ObjectName>> getIds() {
        return objects.entrySet().stream().map(e -> ObjectIntPair.of(e.getKey(), e.getValue().getId())).toList();
    }

    @Override
    public void updateIds() {
        byId.clear();

        objects.forEach((name, key) -> byId.put(key.getId(), key));
    }

    @Override
    public T get(ObjectName name) {
        return objects.get(name).getObject();
    }

    @Override
    public IRegistryKey<T> getKey(ObjectName name) {
        return objects.get(name);
    }

    @Override
    public T get(int id) {
        return byId.get(id).getObject();
    }

    /// The key with network id `id`, or null if there is none (for ids from untrusted input).
    public @Nullable IRegistryKey<T> getKey(int id) {
        return byId.get(id);
    }
}
