use crate::gas::{
    FixedGasList, GasData, GasList, GasListBuilder, GasWorldDaemon, IGasList, Voxel, VoxelPatch,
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
    let mut world = GasWorldDaemon::new(
        GASSES.iter().cloned().collect(),
        FixedGasList::new(atmosphere()),
    );

    let ebs = world.add_ebs(0, 0, 0);
    let ebs2 = world.add_ebs(0, 1, 0);
    world.patch_ebs(
        ebs,
        &[VoxelPatch::new_with_values(0, 15, 0, false, 0, 15)],
        None,
    );
    world.patch_ebs(
        ebs2,
        &[VoxelPatch::new_with_values(0, 0, 0, true, 0, 15)],
        None,
    );

    dbg!(&world.get_gasses(0, 15, 0));

    world.tick_ebs(ebs, None);
    world.tick_ebs(ebs2, None);

    dbg!(&world.get_gasses(0, 16, 0).to_gas_list().to_buffer());

    world.free();

    panic!();
}

#[bench]
fn test_perf(bencher: &mut Bencher) {
    let mut world = GasWorldDaemon::new(
        GASSES.iter().cloned().collect(),
        FixedGasList::new(atmosphere()),
    );

    let ebs = world.add_ebs(0, 0, 0);
    let ebs2 = world.add_ebs(0, 1, 0);
    world.patch_ebs(
        ebs,
        &[VoxelPatch::new_with_values(0, 15, 0, false, 0, 15)],
        None,
    );
    world.patch_ebs(
        ebs2,
        &[VoxelPatch::new_with_values(0, 0, 0, true, 0, 15)],
        None,
    );

    bencher.iter(|| {
        world.tick_ebs(ebs, None);
    });

    world.free();
}
