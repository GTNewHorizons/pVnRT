# Project Knowledge

## Overview
- Project name: pV=nRT
- Description: A physics-based gas simulation mod for Minecraft implementing the ideal gas law (pV=nRT)
- Minecraft version: 1.7.10
- Mod loader: Minecraft Forge (10.13.4.1614)
- Mod ID: `pvnrt`

## Build System
- Build tool: Gradle (Kotlin DSL) with GTNewHorizons convention plugin (`gtnhconvention`)
- Java version: Java 8 target, but modern syntax (up to Java 17) enabled via Jabel
- MCP mappings: stable channel, version 12
- Key build commands:
  - Build: `./gradlew build`
  - Run dev client: `./gradlew runClient --username=Developer`
  - Run dev server: `./gradlew runServer`

## Project Structure
- Main source root: `src/main/java/pvnrt/`
- Mixin source set: `src/mixin/`
- Entry point: `pvnrt.PVNRT` (main `@Mod` class), `pvnrt.PVNRTCore` (`IFMLLoadingPlugin` for early mixin loading)
- Key packages:
  - `pvnrt.gas` — gas system (registry, definitions, state, stacks, collections)
  - `pvnrt.core.data` — low-level data structures for gas simulation
  - `pvnrt.mixin.mixins.early` — early-phase mixins injecting into vanilla classes

## Features / Systems
- **Gas registry**: extensible registry keyed by `ResourceLocation`; built-in gases are Oxygen (O2) and Nitrogen (N2)
- **Gas properties**: molar weight, specific heat capacity, state (GAS/FLUID/SOLID), pressure (pascals), temperature (kelvin)
- **GasStack / GasList**: analogous to Forge ItemStack/inventory — a stack is a gas + amount in mols; a list tracks multiple stacks with energy
- **Atmospheric composition**: defined per world via `WorldGasProvider` interface; default surface atmosphere is 70% N2 / 30% O2 (injected onto `WorldProviderSurface` via mixin)
- **Chunk-level gas tracking** (`EBSGasTracker`): per-EBS (16×16×16) voxel simulation
  - 4 voxel statuses: `OCCLUDED`, `ACTIVE`, `IDLE`, `WORLD_ATMOSPHERE`
  - 4-pass algorithm: detect transferable blocks → flood-fill distance-to-solid → prune distant voxels → allocate gas info structures
  - Occlusion masks track which of the 6 sides can transfer gas (using `ForgeDirection`)
  - Voxel data packed into 16-bit integers (status + occlusion + pointer fields)

## Key Data Structures (`pvnrt.core.data`)
- `SparseSet` — sparse set with generation tracking to prevent use-after-free
- `SimpleSparseSet` — lightweight variant without generation info
- `BooleanArray2D` / `BooleanArray3D` — bit-packed boolean arrays with iterator support; 3D variant uses bit shifts for power-of-2 dimensions
- `PrimitiveBuffer` — generic interface for primitive array-backed buffers with object pooling
- `HeightMap` — interface for querying terrain height at (x, z)
- `EBSGasTracker` — main simulation driver; pools `VoxelData` objects for efficiency

## Architecture & Design Patterns
- Registry pattern: `GasRegistry` uses `ResourceLocation` keys
- Interface-based: `IGas`, `WorldGasProvider`, `PrimitiveBuffer`
- Mixin-based vanilla integration (non-invasive): injects into `ExtendedBlockStorage` and `WorldProviderSurface`
- Proxy pattern: `CommonProxy` / `ClientProxy` for side-aware init
- Object pooling and bit-packing for performance in hot simulation paths

## Dependencies
- Required: GTNHLib v0.9.13 (dev), GTNewHorizons Mixins (UnimMixins, implicit)
- Dev/runtime only: NotEnoughItems 2.7.4 (NEI), non-publishable
- Third-party libraries on classpath: JOML (vector math), GNU Trove (primitive collections), Guava, SLF4J/Log4j

## Development Notes
- Spotless checks are disabled
- Generic injection is enabled for better IDE support
- Mixin debug output is disabled
- Maven publishing is enabled under the GTNH group