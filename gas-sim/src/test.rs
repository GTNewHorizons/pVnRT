use crate::gas::{
    FixedGasList, GasData, GasList, GasListBuilder, GasWorldDaemon, Voxel, VoxelPatch,
};

extern crate test;

use test::Bencher;

const GASSES: &[GasData] = &[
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
        .add(1, 34.78f32, 20f32)
        .add(0, 8.92f32, 20f32)
        .add(2, 0.093f32, 20f32)
        .add(3, 0.04f32 * 0.01f32, 20f32)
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
    let world = GasWorldDaemon::new(
        GASSES.iter().cloned().collect(),
        FixedGasList::new(atmosphere()),
    );

    world.add_ebs(0, 0, 0);
    world.patch_ebs(
        0,
        0,
        0,
        &[
            VoxelPatch::new_with_values(0, 0, 0, false, 0, 15),
            VoxelPatch::new_with_values(0, 1, 0, true, 0, 15),
        ],
        None,
    );

    dbg!(&world.get_gasses(0, 0, 0));

    world.tick_ebs(0, 0, 0, None);

    dbg!(&world.get_gasses(0, 0, 0));

    world.free();
}

#[bench]
fn test_perf(bencher: &mut Bencher) {
    let world = GasWorldDaemon::new(
        GASSES.iter().cloned().collect(),
        FixedGasList::new(atmosphere()),
    );

    world.add_ebs(0, 0, 0);
    world.patch_ebs(
        0,
        0,
        0,
        &[
            VoxelPatch::new_with_values(0, 0, 0, false, 0, 15),
            VoxelPatch::new_with_values(0, 1, 0, true, 0, 15),
        ],
        None,
    );

    bencher.iter(|| {
        world.tick_ebs(0, 0, 0, None);
    });

    world.free();
}
