use jni::{
    JNIEnv,
    objects::{JByteBuffer, JObject, JPrimitiveArray},
};
use jni_export::jni_export;

use crate::gas::{
    FixedGasList, GasData, GasDataInBuffer, GasList, GasStack, GasWorldDaemon, GradientBuffer,
    VoxelPatch,
};

unsafe fn from_byte_buffer<'a, T>(env: &JNIEnv, buffer: &JByteBuffer<'a>) -> &'a [T] {
    unsafe {
        let addr = env
            .get_direct_buffer_address(buffer)
            .expect("buffer to be direct buffer")
            .try_cast_aligned::<T>()
            .expect("buffer to be properly aligned");

        let len = env
            .get_direct_buffer_capacity(buffer)
            .expect("buffer to be direct buffer");

        let len = len / size_of::<T>();

        std::slice::from_raw_parts(addr, len)
    }
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn init(
    env: JNIEnv,
    _this: JObject,
    gas_info: JByteBuffer<'_>,
    atmosphere_buffer: JByteBuffer<'_>,
) -> GasWorldDaemon {
    let data = unsafe { from_byte_buffer::<GasDataInBuffer>(&env, &gas_info) };

    let mut gasses = Vec::new();

    for gas in data {
        if gas.gas_id.0 as usize >= gasses.len() {
            gasses.resize(gas.gas_id.0 as usize + 1, GasData::default());
        }

        gasses[gas.gas_id.0 as usize] = GasData {
            molar_weight: gas.molar_weight,
            specific_heat_capacity: gas.specific_heat_capacity,
        };
    }

    let atmosphere = unsafe { from_byte_buffer::<u32>(&env, &atmosphere_buffer) };

    GasWorldDaemon::new(
        gasses,
        FixedGasList::new(unsafe { GasList::from_buffer(atmosphere) }),
    )
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn free(env: JNIEnv, _this: JObject, world: GasWorldDaemon) {
    world.free();
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn add_ebs(env: JNIEnv, _this: JObject, world: GasWorldDaemon, x: i32, y: i32, z: i32) {
    world.add_ebs(x, y, z);
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn patch_ebs<'local>(
    env: JNIEnv<'local>,
    _this: JObject,
    world: GasWorldDaemon,
    x: i32,
    y: i32,
    z: i32,
    patches: JByteBuffer<'_>,
    track_gradients: bool,
) -> JPrimitiveArray<'local, i8> {
    let patches = unsafe { from_byte_buffer::<VoxelPatch>(&env, &patches) };

    if track_gradients {
        let mut gradients = GradientBuffer::new();

        world.patch_ebs(x, y, z, patches, Some(&mut gradients));

        gradients.as_byte_array(&env)
    } else {
        world.patch_ebs(x, y, z, patches, None);

        JPrimitiveArray::default()
    }
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn tick_ebs<'local>(
    env: JNIEnv<'local>,
    _this: JObject,
    world: GasWorldDaemon,
    x: i32,
    y: i32,
    z: i32,
    track_gradients: bool,
) -> JPrimitiveArray<'local, i8> {
    if track_gradients {
        let mut gradients = GradientBuffer::new();

        world.tick_ebs(x, y, z, Some(&mut gradients));

        gradients.as_byte_array(&env)
    } else {
        world.tick_ebs(x, y, z, None);

        JPrimitiveArray::default()
    }
}
