use core::panic;
use std::{
    collections::HashMap,
    io::{BufRead, Cursor, Read},
};

use crate::gas::{
    FixedGasList, GasData, GasList, GasListBuilder, GasWorldDaemon, IGasList, Voxel, VoxelPatch,
};
use std::hint::black_box;

extern crate test;

use test::Bencher;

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

#[test]
fn test_packing() {
    let mut voxel = VoxelPatch::default();

    voxel.set_z(15);

    assert_eq!(voxel.get_z(), 15);
    assert!(!voxel.get_is_atmosphere());

    voxel.set_is_atmosphere(true);
    voxel.set_z(0);

    assert!(voxel.get_is_atmosphere());
}

#[test]
fn test_simple() {
    let mut world = GasWorldDaemon::new(
        GASSES.iter().cloned().collect(),
        FixedGasList::new(atmosphere(), GASSES),
    );

    let ebs = world.add_ebs(0, 0, 0);
    let ebs2 = world.add_ebs(0, 1, 0);

    for z in 0..16 {
        for y in 8..16 {
            for x in 0..16 {
                world.patch_ebs(
                    ebs,
                    &[VoxelPatch::new_with_values(x, y, z, false, 0, 15)],
                    None,
                );
            }
        }
    }

    for z in 0..16 {
        for x in 0..16 {
            world.patch_ebs(
                ebs2,
                &[VoxelPatch::new_with_values(x, 0, z, true, 0, 15)],
                None,
            );
        }
    }

    assert_eq!(world.get_gasses(0, 15, 0).get_total_amount(), 0f32);

    world.tick_ebs(ebs, None);
    world.tick_ebs(ebs2, None);

    assert_ne!(world.get_gasses(0, 15, 0).get_total_amount(), 0f32);

    let gas1 = world.get_gasses(0, 15, 0).to_gas_list();

    let data = world.save_ebs(ebs);

    world.remove_ebs(ebs);

    dbg!(world.get_gasses(0, 15, 0).to_gas_list());

    let ebs = world.add_ebs(0, 0, 0);
    dbg!(data.len());
    world.load_ebs(ebs, &data[..]);

    assert_eq!(gas1, world.get_gasses(0, 15, 0).to_gas_list());
    dbg!(gas1, world.get_gasses(0, 15, 0).to_gas_list());

    let mut sum = GasList::new();

    for x in 0..16 {
        for y in 0..16 {
            for z in 0..16 {
                let gas = world.get_gasses(x, y, z);

                match gas {
                    crate::gas::GasBuffer::Voxel(voxel) => unsafe {
                        (&mut *voxel).to_gas_list().eject_all(&mut sum);
                    },
                    _ => {}
                }
            }
        }
    }

    dbg!(&sum);

    world.free();

    panic!();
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

#[test]
fn test_parser() {
    let data = include_bytes!("../../run/client/ebs_patch_dump.bin");

    let mut i = 0;

    let mut parsed_data = HashMap::new();

    while i < data.len() {
        let x = read_i32(data, &mut i);
        let y = read_i32(data, &mut i);
        let z = read_i32(data, &mut i);
        let count = read_u32(data, &mut i);

        let mut patches = Vec::new();

        for _ in 0..count as usize {
            patches.push(VoxelPatch::wrap(read_u32(data, &mut i)));
        }

        parsed_data.insert((x, y, z), patches);
    }

    dbg!(parsed_data.len());
}

// #[test]
fn test_advanced() {
    let mut world = GasWorldDaemon::new(
        GASSES.iter().cloned().collect(),
        FixedGasList::new(atmosphere(), GASSES),
    );

    let data = include_bytes!("../../run/client/ebs_patch_dump.bin");

    let mut i = 0;

    let mut ebses = Vec::new();

    let mut has_atmo = None;

    while i < data.len() {
        let x = read_i32(data, &mut i);
        let y = read_i32(data, &mut i);
        let z = read_i32(data, &mut i);
        let count = read_u32(data, &mut i);

        let mut patches = Vec::new();

        for _ in 0..count as usize {
            patches.push(VoxelPatch::wrap(read_u32(data, &mut i)));
        }

        let with_atmo = patches.iter().filter(|p| p.needs_gas_buffer()).count();

        let ebs = world.add_ebs(x, y, z);
        ebses.push(ebs);

        world.patch_ebs(ebs, &patches[..], None);

        if with_atmo > 1000 && has_atmo.is_none() {
            has_atmo = Some((x, y, z, ebs));
        }
    }

    for _ in 0..10 {
        for ebs in &ebses {
            world.tick_ebs(*ebs, None);
        }
    }

    let (ex, ey, ez, has_atmo) = has_atmo.unwrap();

    let mut sum = GasList::new();

    for x in 0..16 {
        for y in 0..16 {
            for z in 0..16 {
                let gas = world.get_gasses((ex << 4) + x, (ey << 4) + y, (ez << 4) + z);

                match gas {
                    crate::gas::GasBuffer::Voxel(voxel) => unsafe {
                        dbg!(&gas);
                        (&mut *voxel).to_gas_list().eject_all(&mut sum);
                    },
                    _ => {}
                }
            }
        }
    }

    dbg!(&sum);

    world.free();

    panic!();
}

// #[bench]
fn test_perf(bencher: &mut Bencher) {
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

    bencher.iter(|| {
        for ebs in &ebses {
            world.tick_ebs(*ebs, None);
        }
    });

    world.free();
}
