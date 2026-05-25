use std::{
    collections::HashMap,
    fs::File,
    io::{BufRead, Cursor, Read},
};

use criterion::{Criterion, criterion_group, criterion_main, measurement::Measurement};
use criterion_perf_events::Perf;
use gas_sim::gas::{
    FixedGasList, GasData, GasList, GasListBuilder, GasWorldDaemon, IGasList, Voxel, VoxelPatch,
};
use perfcnt::linux::{HardwareEventType, PerfCounterBuilderLinux};
use std::hint::black_box;

const GASSES: &[GasData] = &[
    // Null
    GasData {
        molar_weight: 0f32,
        specific_heat_capacity: 0f32,
    },
    // Oxygen
    GasData {
        molar_weight: 32.0f32,
        specific_heat_capacity: 0.919f32,
    },
    // Nitrogen
    GasData {
        molar_weight: 28.0f32,
        specific_heat_capacity: 1.040f32,
    },
    // Argon
    GasData {
        molar_weight: 39.948f32,
        specific_heat_capacity: 0.523f32,
    },
    // CO2
    GasData {
        molar_weight: 44.01f32,
        specific_heat_capacity: 0.846f32,
    },
];

fn atmosphere() -> GasList {
    GasListBuilder::new(GASSES)
        .add(2, 34.78f32, 20f32)
        .add(1, 8.92f32, 20f32)
        .add(3, 0.093f32, 20f32)
        .add(4, 0.04f32 * 0.01f32, 20f32)
        .build()
}

macro_rules! inc {
    ($index:ident) => {{
        let x = *$index;
        *$index += 1;
        x
    }};
}

fn read_u32(data: &[u8], start: &mut usize) -> u32 {
    ((data[inc!(start)] as u32) << 24)
        | ((data[inc!(start)] as u32) << 16)
        | ((data[inc!(start)] as u32) << 8)
        | (data[inc!(start)] as u32)
}

fn read_i32(data: &[u8], start: &mut usize) -> i32 {
    ((data[inc!(start)] as i32) << 24)
        | ((data[inc!(start)] as i32) << 16)
        | ((data[inc!(start)] as i32) << 8)
        | (data[inc!(start)] as i32)
}

fn criterion_benchmark<T: Measurement + 'static>(c: &mut Criterion<T>) {
    let mut world = GasWorldDaemon::new(
        GASSES.iter().cloned().collect(),
        FixedGasList::new(atmosphere(), GASSES),
    );

    let data = include_bytes!("../../run/client/ebs_patch_dump.bin");

    let mut i = 0;

    let mut ebses = Vec::new();

    while i < data.len() {
        let x = read_i32(data, &mut i);
        let y = read_i32(data, &mut i);
        let z = read_i32(data, &mut i);
        let count = read_u32(data, &mut i);

        let mut patches = Vec::new();

        for _ in 0..count as usize {
            patches.push(VoxelPatch::wrap(read_u32(data, &mut i)));
        }

        let ebs = world.add_ebs(x, y, z);
        ebses.push(ebs);

        world.patch_ebs(ebs, &patches[..], None);
    }

    c.bench_function("tick ebses", |b| {
        b.iter(|| {
            coz::begin!("tick");
            for ebs in &ebses {
                world.tick_ebs(*ebs, None);
                coz::progress!();
            }
            coz::end!("tick");
        });
    });

    world.free();
}

criterion_group!(
    name = benches;
    // Attach the Perf measurement to the Criterion config
    config = Criterion::default(); //.with_measurement(Perf::new(PerfCounterBuilderLinux::from_hardware_event(HardwareEventType::CPUCycles)));
    targets = criterion_benchmark
);
criterion_main!(benches);
