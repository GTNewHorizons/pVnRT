use jni::{
    JNIEnv,
    objects::{JByteBuffer, JClass, JPrimitiveArray, JString},
    sys::jsize,
};
use jni_export::jni_export;

use crate::{
    gas::{
        FixedGasList, GasData, GasDataInBuffer, GasList, GasWorldDaemon, GradientBuffer, IGasList,
        Voxel, VoxelPatch, mix,
    },
    sparse_set::Handle,
};

pub unsafe fn from_byte_buffer<'a, T>(env: &JNIEnv, buffer: &JByteBuffer<'a>) -> &'a [T] {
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

pub unsafe fn slice_to_byte_array<'local, T: Sized>(
    env: &JNIEnv<'local>,
    data: &[T],
) -> JPrimitiveArray<'local, i8> {
    let ptr = data.as_ptr();

    let byte_len = data.len() * size_of::<T>();

    let slice = unsafe { std::slice::from_raw_parts(ptr as *const i8, byte_len) };

    let array = env
        .new_byte_array(byte_len as jsize)
        .expect("array to be constructed");

    env.set_byte_array_region(&array, 0, slice)
        .expect("data should upload");

    array
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn init(
    env: JNIEnv,
    _this: JClass,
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

    let atmosphere = FixedGasList::new(unsafe { GasList::from_buffer(atmosphere) }, &gasses[..]);

    GasWorldDaemon::new(gasses, atmosphere)
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn free(_env: JNIEnv, _this: JClass, world: GasWorldDaemon) {
    world.free();
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn add_ebs(
    _env: JNIEnv,
    _this: JClass,
    mut world: GasWorldDaemon,
    x: i32,
    y: i32,
    z: i32,
) -> u64 {
    world.add_ebs(x, y, z).raw()
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn patch_ebs<'local>(
    env: JNIEnv<'local>,
    _this: JClass,
    world: GasWorldDaemon,
    ebs: u64,
    patches: JByteBuffer<'_>,
    track_gradients: bool,
) -> JPrimitiveArray<'local, i8> {
    let patches = unsafe { from_byte_buffer::<VoxelPatch>(&env, &patches) };

    if track_gradients {
        let mut gradients = GradientBuffer::new();

        world.patch_ebs(Handle::from_raw(ebs), patches, Some(&mut gradients));

        gradients.as_byte_array(&env)
    } else {
        world.patch_ebs(Handle::from_raw(ebs), patches, None);

        JPrimitiveArray::default()
    }
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn tick_ebs<'local>(
    env: JNIEnv<'local>,
    _this: JClass,
    mut world: GasWorldDaemon,
    ebs: u64,
    track_gradients: bool,
) -> JPrimitiveArray<'local, i8> {
    if track_gradients {
        let mut gradients = GradientBuffer::new();

        world.tick_ebs(Handle::from_raw(ebs), Some(&mut gradients));

        gradients.as_byte_array(&env)
    } else {
        world.tick_ebs(Handle::from_raw(ebs), None);

        JPrimitiveArray::default()
    }
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn get_voxel_status<'local>(
    env: JNIEnv<'local>,
    _this: JClass,
    world: GasWorldDaemon,
    x: i32,
    y: i32,
    z: i32,
) -> JString<'local> {
    let voxel = world.get_voxel(x, y, z);

    env.new_string(format!("Voxel @ {x},{y},{z}: {voxel}"))
        .expect("expected status string to be made")
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn get_voxel_contents<'local>(
    env: JNIEnv<'local>,
    _this: JClass,
    world: GasWorldDaemon,
    x: i32,
    y: i32,
    z: i32,
) -> JPrimitiveArray<'local, i8> {
    let gasses = world.get_gasses(x, y, z).to_gas_list();

    unsafe { slice_to_byte_array(&env, &gasses.to_buffer()[..]) }
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn add_gas<'local>(
    env: JNIEnv<'local>,
    _this: JClass,
    world: GasWorldDaemon,
    x: i32,
    y: i32,
    z: i32,
    gas: JByteBuffer<'local>,
) {
    let mut gasses = world.get_gasses(x, y, z);

    let mut inject = unsafe { GasList::from_buffer(from_byte_buffer::<u32>(&env, &gas)) };

    inject.eject_all(&mut gasses);

    world.wake_at(x, y, z);
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn save_ebs<'local>(
    env: JNIEnv<'local>,
    _this: JClass,
    world: GasWorldDaemon,
    ebs: u64,
) -> JPrimitiveArray<'local, i8> {
    let data = world.save_ebs(Handle::from_raw(ebs));
    unsafe { slice_to_byte_array(&env, &data) }
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn load_ebs<'local>(
    env: JNIEnv<'local>,
    _this: JClass,
    world: GasWorldDaemon,
    ebs: u64,
    data: JPrimitiveArray<'local, i8>,
) {
    let len = env.get_array_length(&data).unwrap_or(0) as usize;
    if len == 0 {
        return;
    }
    let mut buf = vec![0i8; len];
    env.get_byte_array_region(&data, 0, &mut buf).expect("read byte array");
    let bytes: Vec<u8> = buf.iter().map(|&b| b as u8).collect();
    world.load_ebs(Handle::from_raw(ebs), &bytes);
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn get_voxel<'local>(
    _env: JNIEnv<'local>,
    _this: JClass,
    world: GasWorldDaemon,
    x: i32,
    y: i32,
    z: i32,
) -> Voxel {
    world.get_voxel(x, y, z)
}

#[jni_export("pvnrt.rust.NativeGasSimulator")]
pub unsafe fn mix_gas<'local>(
    _env: JNIEnv<'local>,
    _this: JClass,
    world: GasWorldDaemon,
    x1: i32,
    y1: i32,
    z1: i32,
    x2: i32,
    y2: i32,
    z2: i32,
    pressure_bias: f32,
    check_valve: bool,
) -> f32 {
    let (ta, va) = match world.get_tracker_and_voxel(x1, y1, z1) {
        Some(t) => t,
        None => {
            return 0f32;
        }
    };
    let (tb, vb) = match world.get_tracker_and_voxel(x2, y2, z2) {
        Some(t) => t,
        None => {
            return 0f32;
        }
    };

    let mut a = world.get_gasses_fast(unsafe { &mut *ta }, va);
    let mut b = world.get_gasses_fast(unsafe { &mut *tb }, vb);

    mix(
        &mut a,
        &mut b,
        va.get_volume(),
        vb.get_volume(),
        pressure_bias,
        check_valve,
        &world.gasses,
    )
}
