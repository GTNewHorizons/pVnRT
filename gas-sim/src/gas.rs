use core::panic;
use std::{
    collections::HashMap,
    fmt::{Debug, Display},
    iter::Empty,
    mem::{transmute, transmute_copy},
    ops::{Deref, DerefMut},
    pin::Pin,
    sync::Arc,
};

use bit_set::BitSet;
use jni::{JNIEnv, objects::JPrimitiveArray, sys::jsize};
use jni_export::bit_struct;
use num::Num;
use smallvec::SmallVec;

use crate::simple_sparse_set::SimpleSparseSet;

const FULLY_OCCLUDED: u32 = 0b11_1111;

pub fn map<T: Num + Copy>(x: T, in_min: T, in_max: T, out_min: T, out_max: T) -> T {
    (x - in_min) * (out_max - out_min) / (in_max - in_min) + out_min
}

bit_struct! {
    pub struct Voxel: u32 {
        gas_pointer: usize [0..12],
        has_gas_pointer: bool [13],
        is_atmosphere: bool [14],
        occlusion_mask: u32 [15..21],
        packed_volume: u32 [22..26],
    }
}

impl Voxel {
    pub fn clear_gas_pointer(&mut self) {
        self.set_gas_pointer(0);
        self.set_has_gas_pointer(false);
    }

    pub fn get_volume(&self) -> f32 {
        return map(self.get_packed_volume() as f32, 0f32, 15f32, 0f32, 1f32);
    }

    pub fn set_volume(&mut self, volume: f32) {
        let quantized = map(volume, 0f32, 1f32, 0f32, 15f32) as u32;

        self.set_packed_volume(quantized);
    }

    pub fn is_fully_occluded(&self) -> bool {
        self.get_occlusion_mask() == FULLY_OCCLUDED
    }
}

impl Debug for Voxel {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_fmt(format_args!(
            "VoxelView{{is atmosphere={}, has gas={}, gas pointer={}, occlusion={}, volume={}m^3}}",
            self.get_is_atmosphere(),
            self.get_has_gas_pointer(),
            self.get_gas_pointer(),
            self.get_occlusion_mask(),
            self.get_volume(),
        ))
    }
}

impl Display for Voxel {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        Debug::fmt(&self, f)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub struct GasId(pub u32);

impl From<u32> for GasId {
    fn from(value: u32) -> Self {
        Self(value)
    }
}

impl From<GasId> for u32 {
    fn from(value: GasId) -> Self {
        value.0
    }
}

impl Deref for GasId {
    type Target = u32;

    fn deref(&self) -> &Self::Target {
        &self.0
    }
}

#[derive(Debug, Clone)]
#[repr(C)]
pub struct GasStack {
    pub gas: GasId,
    pub amount: f32,
}

/// Shared interface for gas lists, mirroring Java's IGasList / MutableGasList.
///
/// `other` parameters use the concrete `GasList` type because in practice all
/// gas buffers in the simulation are mutable lists; using a trait object here
/// would only add overhead without enabling new behaviour.
pub trait IGasList {
    fn total_amount(&self) -> f32;
    fn get_energy(&self) -> f32;

    /// Adds `amount` mols of `gas` carrying `energy` joules.
    fn add(&mut self, gas: GasId, amount: f32, energy: f32);

    /// Moves all contents into `other`, clearing `self`.
    fn eject_all(&mut self, other: &mut impl IGasList);

    /// Moves `ratio` of each stack into `other`.
    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32);

    /// Iterates over all contained gasses
    fn iter(&self) -> impl Iterator<Item = &GasStack>;

    /// Returns an independent `GasList` snapshot of this list's contents.
    /// Matches Java's `IGasList.clone()` return type.
    fn to_gas_list(&self) -> GasList;

    fn get_contents(&self) -> &[GasStack];

    fn extract(&mut self, index: usize, amount: f32, energy: f32);
}

unsafe fn transmute_slice<'a, A, B>(slice: &'a [A]) -> &'a [B] {
    let byte_len = slice.len() * size_of::<A>();

    unsafe { std::slice::from_raw_parts(slice.as_ptr() as *const B, byte_len / size_of::<B>()) }
}

unsafe fn transmute_slice_mut<'a, A, B>(slice: &'a mut [A]) -> &'a mut [B] {
    let byte_len = slice.len() * size_of::<A>();

    unsafe { std::slice::from_raw_parts_mut(slice.as_ptr() as *mut B, byte_len / size_of::<B>()) }
}

#[derive(Debug, Clone, Default)]
pub struct GasList {
    pub contents: SmallVec<[GasStack; 4]>,
    pub energy: f32,
}

impl GasList {
    pub unsafe fn from_buffer(buffer: &[u32]) -> Self {
        let energy = f32::from_bits(buffer[0]);

        let buffer = unsafe { transmute_slice::<_, GasStack>(&buffer[1..]) };

        Self {
            contents: buffer.iter().cloned().collect(),
            energy,
        }
    }

    pub fn to_buffer(&self) -> Vec<u32> {
        let mut out = Vec::new();

        out.push(f32::to_bits(self.energy));

        for stack in self.contents.iter() {
            unsafe {
                out.extend_from_slice(&transmute::<_, [u32; 2]>(stack));
            }
        }

        out
    }
}

impl IGasList for GasList {
    fn total_amount(&self) -> f32 {
        self.contents.iter().map(|s| s.amount).sum()
    }

    fn get_energy(&self) -> f32 {
        self.energy
    }

    fn add(&mut self, gas: GasId, amount: f32, energy: f32) {
        self.energy += energy;
        for stack in &mut self.contents {
            if stack.gas == gas {
                stack.amount += amount;
                return;
            }
        }
        self.contents.push(GasStack { gas, amount });
    }

    /// Moves all contents into `other`, clearing `self`. Distributes energy
    /// proportionally to mols, matching GasList.ejectAll.
    fn eject_all(&mut self, other: &mut impl IGasList) {
        let n_total = self.total_amount();
        let e_per_mol = if n_total > 0.0 {
            self.energy / n_total
        } else {
            0.0
        };

        for i in 0..self.contents.len() {
            let amount = self.contents[i].amount;
            let gas = self.contents[i].gas;
            other.add(gas, amount, e_per_mol * amount);
        }

        self.contents.clear();
        self.energy = 0.0;
    }

    /// Moves `ratio` of each gas stack into `other`, matching GasList.ejectRatio.
    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32) {
        let n_total = self.total_amount();
        let e_per_mol = if n_total > 0.0 {
            self.energy / n_total
        } else {
            0.0
        };

        for i in 0..self.contents.len() {
            let xfer = self.contents[i].amount * ratio;
            self.contents[i].amount -= xfer;
            other.add(self.contents[i].gas, xfer, e_per_mol * xfer);
        }

        // Equivalent to summing (e_per_mol * xfer_i) inside the loop.
        self.energy -= e_per_mol * n_total * ratio;
    }

    fn iter(&self) -> impl Iterator<Item = &GasStack> {
        self.contents.iter()
    }

    fn to_gas_list(&self) -> GasList {
        self.clone()
    }

    fn get_contents(&self) -> &[GasStack] {
        &self.contents
    }

    fn extract(&mut self, index: usize, amount: f32, energy: f32) {
        self.contents[index].amount -= amount;
        self.energy -= energy;
    }
}

pub struct GasListBuilder<'a> {
    pub gasses: &'a [GasData],
    pub list: GasList,
}

impl<'a> GasListBuilder<'a> {
    pub fn new(gasses: &'a [GasData]) -> Self {
        Self {
            gasses,
            list: GasList::default(),
        }
    }

    pub fn add(mut self, gas: impl Into<GasId>, mols: f32, celcius: f32) -> Self {
        let gas: GasId = gas.into();

        self.list.add(
            gas,
            mols,
            mols * self.gasses[gas.0 as usize].specific_heat_capacity
                * self.gasses[gas.0 as usize].molar_weight
                * (celcius + 273f32),
        );

        self
    }

    pub fn build(self) -> GasList {
        self.list
    }
}

/// Computes total moles and total heat capacity (J/K) for a slice of gas stacks.
/// Heat capacity uses Cp_total = Σ(n_i · SHC_i · M_i), matching GasList.mix.
fn gas_mols_and_heat_cap(gasses: &[GasStack], gas_data: &[GasData]) -> (f32, f32) {
    let mut mols = 0.0f32;
    let mut heat_cap = 0.0f32;
    for stack in gasses {
        if let Some(data) = gas_data.get(*stack.gas as usize) {
            mols += stack.amount;
            heat_cap += stack.amount * data.specific_heat_capacity * data.molar_weight;
        }
    }
    (mols, heat_cap)
}

/// Exchanges gas between two buffers according to their pressure difference,
/// matching GasList.mix. Returns the signed moles transferred: positive means
/// A → B, negative means B → A.
///
/// `gas_data` provides molar weight and specific heat capacity indexed by GasId.
fn mix(
    a: &mut GasBuffer,
    b: &mut GasBuffer,
    volume_a: f32,
    volume_b: f32,
    pressure_bias: f32,
    gas_data: &[GasData],
) -> f32 {
    if matches!(b, GasBuffer::Empty(_)) {
        return 0f32;
    }

    const DEFAULT_TEMPERATURE: f32 = 293.0; // K, fallback for empty/unheated voxels
    const R: f32 = 8.314; // J/(mol·K)

    // --- Compute pressure for each side ---

    let (mols_a, heat_cap_a) = gas_mols_and_heat_cap(&a.get_contents(), gas_data);
    let energy_a = a.get_energy();

    let (mols_b, heat_cap_b) = gas_mols_and_heat_cap(b.get_contents(), gas_data);
    let energy_b = b.get_energy();

    // T = H / Cp_total; clamp to ≥ 1 K to avoid unphysical negatives.
    let temp_a = if heat_cap_a > 0.0 {
        (energy_a / heat_cap_a).max(1.0)
    } else {
        DEFAULT_TEMPERATURE
    };
    let temp_b = if heat_cap_b > 0.0 {
        (energy_b / heat_cap_b).max(1.0)
    } else {
        DEFAULT_TEMPERATURE
    };

    // pV = nRT
    let pressure_a = mols_a * R * temp_a / volume_a + pressure_bias;
    let pressure_b = mols_b * R * temp_b / volume_b;

    let delta_p = pressure_a - pressure_b;
    let total_p = pressure_a + pressure_b;

    if total_p == 0.0 || delta_p == 0.0 {
        return 0.0;
    }

    // frac is derived so there is no pressure overshoot after the transfer.
    let frac = delta_p.abs() / (total_p * 2.0);

    let mut moved = 0.0f32;

    // pv = nRT

    if delta_p > 0.0 {
        // --- Flow: A → B ---
        let energy_density_a = if mols_a > 0.0 { energy_a / mols_a } else { 0.0 };

        for i in 0..a.get_contents().len() {
            let gas = a.get_contents()[i].gas;
            let amount = a.get_contents()[i].amount * frac;

            a.extract(i, amount, energy_density_a * amount);
            b.add(gas, amount, energy_density_a * amount);

            moved += amount;
        }
    } else {
        // --- Flow: B → A ---

        let energy_density_b = if mols_b > 0.0 { energy_b / mols_b } else { 0.0 };

        for i in 0..b.get_contents().len() {
            let gas = b.get_contents()[i].gas;
            let amount = b.get_contents()[i].amount * frac;

            b.extract(i, amount, energy_density_b * amount);
            a.add(gas, amount, energy_density_b * amount);

            moved -= amount;
        }
    }

    moved
}

#[derive(Debug, Clone)]
pub struct GasListPointer(Pin<Box<GasList>>);

impl Default for GasListPointer {
    fn default() -> Self {
        Self(Box::pin(Default::default()))
    }
}

/// A gas list that acts as an infinite, immutable reservoir.
/// All write operations are no-ops; reads and `eject_ratio` delegate to the
/// inner `base` without modifying it. Matches Java's `FixedGasList`.
#[derive(Debug, Clone)]
pub struct FixedGasList {
    pub base: GasList,
}

impl FixedGasList {
    pub fn new(base: GasList) -> Self {
        Self { base }
    }
}

impl IGasList for FixedGasList {
    fn total_amount(&self) -> f32 {
        self.base.total_amount()
    }

    fn get_energy(&self) -> f32 {
        self.base.energy
    }

    /// No-op: the reservoir composition never changes.
    fn add(&mut self, _gas: GasId, _amount: f32, _energy: f32) {}

    /// No-op: the reservoir cannot be emptied.
    fn eject_all(&mut self, _other: &mut impl IGasList) {}

    /// Donates `ratio` of each base stack to `other` without modifying `self`.
    /// Matches FixedGasList.ejectRatio: an infinite source that never depletes.
    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32) {
        let n_total = self.base.total_amount();
        let e_per_mol = if n_total > 0.0 {
            self.base.energy / n_total
        } else {
            0.0
        };

        for i in 0..self.base.contents.len() {
            let amount = self.base.contents[i].amount;
            let gas = self.base.contents[i].gas;
            let xfer = amount * ratio;
            other.add(gas, xfer, e_per_mol * xfer);
        }
    }

    fn iter(&self) -> impl Iterator<Item = &GasStack> {
        self.base.iter()
    }

    fn to_gas_list(&self) -> GasList {
        self.base.clone()
    }

    fn get_contents(&self) -> &[GasStack] {
        self.base.get_contents()
    }

    fn extract(&mut self, _index: usize, _amount: f32, _energy: f32) {}
}

#[derive(Debug)]
pub struct EmptyGasList;

impl IGasList for EmptyGasList {
    fn total_amount(&self) -> f32 {
        0f32
    }

    fn get_energy(&self) -> f32 {
        0f32
    }

    fn add(&mut self, _gas: GasId, _amount: f32, _energy: f32) {}

    fn eject_all(&mut self, _other: &mut impl IGasList) {}

    fn eject_ratio(&mut self, _other: &mut impl IGasList, _ratio: f32) {}

    fn iter(&self) -> impl Iterator<Item = &GasStack> {
        Empty::default()
    }

    fn to_gas_list(&self) -> GasList {
        GasList::default()
    }

    fn get_contents(&self) -> &[GasStack] {
        &[]
    }

    fn extract(&mut self, _index: usize, _amount: f32, _energy: f32) {}
}

pub enum GasBuffer {
    Empty(EmptyGasList),
    Voxel(*mut GasList),
    World(Arc<FixedGasList>),
}

impl Debug for GasBuffer {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Empty(arg0) => f.debug_tuple("Empty").field(arg0).finish(),
            Self::Voxel(arg0) => f.debug_tuple("Voxel").field(unsafe { &**arg0 }).finish(),
            Self::World(arg0) => f.debug_tuple("World").field(arg0).finish(),
        }
    }
}

impl IGasList for GasBuffer {
    fn total_amount(&self) -> f32 {
        match self {
            GasBuffer::Empty(_) => 0f32,
            GasBuffer::Voxel(l) => unsafe { (**l).total_amount() },
            GasBuffer::World(l) => l.total_amount(),
        }
    }

    fn get_energy(&self) -> f32 {
        match self {
            GasBuffer::Empty(_) => 0f32,
            GasBuffer::Voxel(l) => unsafe { (**l).get_energy() },
            GasBuffer::World(l) => l.get_energy(),
        }
    }

    fn add(&mut self, gas: GasId, amount: f32, energy: f32) {
        match self {
            GasBuffer::Empty(_) => {}
            GasBuffer::Voxel(l) => unsafe { (**l).add(gas, amount, energy) },
            GasBuffer::World(_) => {}
        }
    }

    fn eject_all(&mut self, other: &mut impl IGasList) {
        match self {
            GasBuffer::Empty(_) => {}
            GasBuffer::Voxel(l) => unsafe { (**l).eject_all(other) },
            GasBuffer::World(_) => {}
        }
    }

    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32) {
        match self {
            GasBuffer::Empty(_) => {}
            GasBuffer::Voxel(l) => unsafe { (**l).eject_ratio(other, ratio) },
            GasBuffer::World(_) => {}
        }
    }

    fn iter(&self) -> impl Iterator<Item = &GasStack> {
        match self {
            GasBuffer::Empty(l) => Box::new(l.iter()) as Box<dyn Iterator<Item = &GasStack>>,
            GasBuffer::Voxel(l) => {
                Box::new(unsafe { (**l).iter() }) as Box<dyn Iterator<Item = &GasStack>>
            }
            GasBuffer::World(l) => Box::new(l.iter()) as Box<dyn Iterator<Item = &GasStack>>,
        }
    }

    fn to_gas_list(&self) -> GasList {
        match self {
            GasBuffer::Empty(l) => l.to_gas_list(),
            GasBuffer::Voxel(l) => unsafe { (**l).to_gas_list() },
            GasBuffer::World(l) => l.to_gas_list(),
        }
    }

    fn get_contents(&self) -> &[GasStack] {
        match self {
            GasBuffer::Empty(l) => l.get_contents(),
            GasBuffer::Voxel(l) => unsafe { (**l).get_contents() },
            GasBuffer::World(l) => l.get_contents(),
        }
    }

    fn extract(&mut self, index: usize, amount: f32, energy: f32) {
        match self {
            GasBuffer::Empty(_) => {}
            GasBuffer::Voxel(l) => unsafe { (**l).extract(index, amount, energy) },
            GasBuffer::World(_) => {}
        }
    }
}

/// The six axis-aligned directions, mirroring ForgeDirection's VALID_DIRECTIONS.
/// Ordinals match ForgeDirection: Down=0, Up=1, North=2, South=3, West=4, East=5,
/// so `flag()` values are identical to ForgeDirection.flag.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Direction {
    Down,
    Up,
    North,
    South,
    West,
    East,
}

impl Direction {
    pub const VALID: [Direction; 6] = [
        Direction::Down,
        Direction::Up,
        Direction::North,
        Direction::South,
        Direction::West,
        Direction::East,
    ];

    /// (dx, dy, dz) block offsets, matching ForgeDirection.offsetX/Y/Z.
    pub fn offset(self) -> (i32, i32, i32) {
        match self {
            Direction::Down => (0, -1, 0),
            Direction::Up => (0, 1, 0),
            Direction::North => (0, 0, -1),
            Direction::South => (0, 0, 1),
            Direction::West => (-1, 0, 0),
            Direction::East => (1, 0, 0),
        }
    }

    /// Bitmask for this direction, matching ForgeDirection.flag.
    pub fn flag(self) -> u32 {
        1 << self as u32
    }

    pub fn opposite(self) -> Direction {
        match self {
            Direction::Down => Direction::Up,
            Direction::Up => Direction::Down,
            Direction::North => Direction::South,
            Direction::South => Direction::North,
            Direction::West => Direction::East,
            Direction::East => Direction::West,
        }
    }
}

pub struct EBSGasTracker {
    pub x: i32,
    pub y: i32,
    pub z: i32,

    pub voxels: [Voxel; 16 * 16 * 16],
    pub active_voxels: BitSet,
    pub gasses: SimpleSparseSet<GasListPointer>,
}

impl EBSGasTracker {
    pub fn get_voxel(&self, x: u32, y: u32, z: u32) -> Voxel {
        if x >= 16 {
            panic!("invalid value for x: {x}");
        }
        if y >= 16 {
            panic!("invalid value for y: {y}");
        }
        if z >= 16 {
            panic!("invalid value for z: {z}");
        }

        self.voxels[((z * 16 + y) * 16 + x) as usize]
    }

    pub fn set_voxel(&mut self, x: u32, y: u32, z: u32, voxel: Voxel) {
        if x >= 16 {
            panic!("invalid value for x: {x}");
        }
        if y >= 16 {
            panic!("invalid value for y: {y}");
        }
        if z >= 16 {
            panic!("invalid value for z: {z}");
        }

        self.voxels[((z * 16 + y) * 16 + x) as usize] = voxel
    }
}

pub struct GasWorld {
    pub gasses: Arc<Vec<GasData>>,
    pub atmosphere: Arc<FixedGasList>,
    pub trackers: HashMap<(i32, i32, i32), Pin<Box<EBSGasTracker>>>,
}

impl GasWorld {
    pub fn get_gasses(&self, x: i32, y: i32, z: i32) -> GasBuffer {
        let (key, lx, ly, lz) = resolve_tracker(x >> 4, y >> 4, z >> 4, x, y, z);

        let tracker = match self.trackers.get(&key) {
            Some(t) => t,
            None => {
                return GasBuffer::Empty(EmptyGasList);
            }
        };

        let voxel = tracker.get_voxel(lx, ly, lz);

        if voxel.get_is_atmosphere() {
            GasBuffer::World(self.atmosphere.clone())
        } else if voxel.is_fully_occluded() || !voxel.get_has_gas_pointer() {
            GasBuffer::Empty(EmptyGasList)
        } else {
            let gasses = &tracker
                .gasses
                .get(voxel.get_gas_pointer())
                .expect("gas pointer to be valid")
                .0;

            let ptr: *const GasList = &**gasses;

            GasBuffer::Voxel(ptr.cast_mut())
        }
    }
}

#[derive(Debug, Clone, Default)]
pub struct GasData {
    pub molar_weight: f32,
    pub specific_heat_capacity: f32,
}

#[derive(Debug, Clone, Copy)]
#[repr(transparent)]
pub struct Gradient(u32);

pub struct GradientBuffer {
    pub gradients: Vec<Gradient>,
}

impl GradientBuffer {
    pub fn new() -> Self {
        Self {
            gradients: Vec::new(),
        }
    }

    /// Packs a gradient entry into the buffer, matching GradientBuffer.addGradient.
    ///
    /// Layout (matches Java GradientView):
    /// - Bits  0– 3: X position (0–15, masked)
    /// - Bits  4– 7: Y position (0–15, masked)
    /// - Bits  8–11: Z position (0–15, masked)
    /// - Bits 12–16: X gradient (0–31, mapped from [-2, +2] via scale 8, bias +15)
    /// - Bits 17–21: Y gradient
    /// - Bits 22–26: Z gradient
    pub fn add_gradient(&mut self, x: u32, y: u32, z: u32, gx: f32, gy: f32, gz: f32) {
        let encode = |v: f32| -> u32 {
            ((v * 8.0) as i32).clamp(-15, 15) as u32 + 15 // 0..=30, fits in 5 bits (& 31)
        };

        let packed = ((x & 0xF) as u32)
            | (((y & 0xF) as u32) << 4)
            | (((z & 0xF) as u32) << 8)
            | ((encode(gx) & 31) << 12)
            | ((encode(gy) & 31) << 17)
            | ((encode(gz) & 31) << 22);

        self.gradients.push(Gradient(packed));
    }

    pub fn as_byte_array<'local>(&self, env: &JNIEnv<'local>) -> JPrimitiveArray<'local, i8> {
        let ptr = self.gradients.as_ptr().cast::<i8>();

        let slice = unsafe { std::slice::from_raw_parts(ptr, self.gradients.len()) };

        let array = env
            .new_byte_array(self.gradients.len() as jsize)
            .expect("array to be constructed");

        env.set_byte_array_region(&array, 0, slice)
            .expect("gradients should upload");

        array
    }
}

/// Resolves a voxel coordinate that may cross an EBS boundary into a
/// (tracker key, local x/y/z) pair, matching EBSGasTracker.getRelativeTracker.
fn resolve_tracker(
    ebs_x: i32,
    ebs_y: i32,
    ebs_z: i32,
    x: i32,
    y: i32,
    z: i32,
) -> ((i32, i32, i32), u32, u32, u32) {
    if (0..16).contains(&x) && (0..16).contains(&y) && (0..16).contains(&z) {
        ((ebs_x, ebs_y, ebs_z), x as u32, y as u32, z as u32)
    } else {
        // Arithmetic right shift: negative coords step into the neighbouring EBS.
        let tx = ebs_x + (x >> 4);
        let ty = ebs_y + (y >> 4);
        let tz = ebs_z + (z >> 4);
        (
            (tx, ty, tz),
            (x & 0xF) as u32,
            (y & 0xF) as u32,
            (z & 0xF) as u32,
        )
    }
}

/// Ejects all gas from `gas` into the open adjacent voxels, distributing it
/// proportionally among them. Matches EBSGasTracker.pushGasOut.
///
/// `gas` must already have been removed from the tracker's gas buffer before
/// calling this (matching the Java call site).
pub fn push_gas_out(
    trackers: &mut HashMap<(i32, i32, i32), Pin<Box<EBSGasTracker>>>,
    ebs_x: i32,
    ebs_y: i32,
    ebs_z: i32,
    x: u32,
    y: u32,
    z: u32,
    mut gas: GasList,
    gradients: &mut Option<&mut GradientBuffer>,
) {
    // --- Pass 1: find which adjacent voxels can accept gas ---

    let occlusion_mask = match trackers.get(&(ebs_x, ebs_y, ebs_z)) {
        Some(t) => t.get_voxel(x, y, z).get_occlusion_mask(),
        None => return,
    };

    let mut presence: u32 = 0;

    for &dir in &Direction::VALID {
        if (occlusion_mask as u32 & dir.flag()) != 0 {
            continue;
        }

        let (dx, dy, dz) = dir.offset();
        let x2 = x as i32 + dx;
        let y2 = y as i32 + dy;
        let z2 = z as i32 + dz;

        let (key, lx, ly, lz) = resolve_tracker(ebs_x, ebs_y, ebs_z, x2, y2, z2);

        let secondary = match trackers.get(&key) {
            Some(t) => t.get_voxel(lx, ly, lz),
            None => continue,
        };

        if secondary.is_fully_occluded() {
            continue;
        }

        if (secondary.get_occlusion_mask() & dir.opposite().flag()) != 0 {
            continue;
        }

        // Only non-atmosphere voxels with an allocated gas list can receive gas.
        if secondary.get_is_atmosphere() || !secondary.get_has_gas_pointer() {
            continue;
        }

        presence |= dir.flag();
    }

    if presence == 0 {
        return;
    }

    let total_amount_fraction = gas.total_amount() / presence.count_ones() as f32;

    // --- Pass 2: distribute gas into the open adjacent voxels ---

    for &dir in &Direction::VALID {
        if presence & dir.flag() == 0 {
            continue;
        }

        let remaining = presence.count_ones();

        if remaining == 0 {
            break;
        }

        let (dx, dy, dz) = dir.offset();
        let x2 = x as i32 + dx;
        let y2 = y as i32 + dy;
        let z2 = z as i32 + dz;

        let (key, lx, ly, lz) = resolve_tracker(ebs_x, ebs_y, ebs_z, x2, y2, z2);

        let tracker = match trackers.get_mut(&key) {
            Some(t) => t,
            None => continue,
        };

        let ptr = tracker.get_voxel(lx, ly, lz).get_gas_pointer();

        let secondary_gas = match tracker.gasses.get_mut(ptr) {
            Some(g) => &mut *g.0,
            None => continue,
        };

        if remaining == 1 {
            gas.eject_all(secondary_gas);
        } else {
            gas.eject_ratio(secondary_gas, 1.0 / remaining as f32);
        }

        presence &= !dir.flag();

        if let Some(grads) = gradients {
            grads.add_gradient(
                x,
                y,
                z,
                dx as f32 * total_amount_fraction,
                dy as f32 * total_amount_fraction,
                dz as f32 * total_amount_fraction,
            );
        }
    }
}

#[repr(C)]
pub struct GasDataInBuffer {
    pub gas_id: GasId,
    pub molar_weight: f32,
    pub specific_heat_capacity: f32,
}

bit_struct! {
    pub struct VoxelPatch: u32 {
        x: u32 [0..4],
        y: u32 [4..8],
        z: u32 [8..12],
        is_atmosphere: bool [13],
        occlusion_mask: u32 [14..20],
        volume: u32 [21..27],
    }
}

impl VoxelPatch {
    pub fn new_with_values(
        x: u32,
        y: u32,
        z: u32,
        is_atmosphere: bool,
        occlusion_mask: u32,
        volume: u32,
    ) -> Self {
        let mut this = Self::default();

        this.set_x(x);
        this.set_y(y);
        this.set_z(z);
        this.set_is_atmosphere(is_atmosphere);
        this.set_occlusion_mask(occlusion_mask);
        this.set_volume(volume);

        this
    }

    pub fn is_fully_occluded(&self) -> bool {
        self.get_occlusion_mask() == FULLY_OCCLUDED
    }

    pub fn needs_gas_buffer(&self) -> bool {
        !self.is_fully_occluded() && !self.get_is_atmosphere()
    }
}

#[derive(Debug, Clone, Copy)]
#[repr(transparent)]
pub struct GasWorldDaemon {
    world: *mut GasWorld,
}

impl Deref for GasWorldDaemon {
    type Target = GasWorld;

    fn deref(&self) -> &Self::Target {
        unsafe { &*self.world }
    }
}

impl DerefMut for GasWorldDaemon {
    fn deref_mut(&mut self) -> &mut Self::Target {
        unsafe { &mut *self.world }
    }
}

impl GasWorldDaemon {
    pub fn new(gasses: Vec<GasData>, atmosphere: FixedGasList) -> Self {
        let world = Box::new(GasWorld {
            gasses: Arc::new(gasses),
            atmosphere: Arc::new(atmosphere),
            trackers: HashMap::new(),
        });

        Self {
            world: Box::into_raw(world),
        }
    }

    pub fn free(&self) {
        unsafe {
            drop(Box::from_raw(self.world));
        }
    }

    pub fn add_ebs(&self, x: i32, y: i32, z: i32) {
        unsafe {
            (*self.world).trackers.insert(
                (x, y, z),
                Box::pin(EBSGasTracker {
                    x,
                    y,
                    z,
                    voxels: [Default::default(); _],
                    active_voxels: BitSet::new(),
                    gasses: SimpleSparseSet::new(),
                }),
            );
        }
    }

    pub fn patch_ebs(
        &self,
        x: i32,
        y: i32,
        z: i32,
        patches: &[VoxelPatch],
        mut gradients: Option<&mut GradientBuffer>,
    ) {
        let world = unsafe { &mut *self.world };

        let tracker: *mut EBSGasTracker = match world.trackers.get_mut(&(x, y, z)) {
            Some(x) => &mut **x,
            None => panic!("Expected {x},{y},{z} to be valid EBSGasTracker"),
        };

        unsafe {
            for patch in patches {
                let mut existing =
                    (*tracker).get_voxel(patch.get_x(), patch.get_y(), patch.get_z());

                if !existing.get_has_gas_pointer() && patch.needs_gas_buffer() {
                    let pointer = (*tracker).gasses.insert(Default::default());

                    existing.set_gas_pointer(pointer);
                    existing.set_has_gas_pointer(true);

                    (*tracker).active_voxels.insert(
                        ((patch.get_z() * 16 + patch.get_y()) * 16 + patch.get_x()) as usize,
                    );
                } else if existing.get_has_gas_pointer() && !patch.needs_gas_buffer() {
                    let gas = (*tracker)
                        .gasses
                        .remove(existing.get_gas_pointer() as usize);
                    existing.clear_gas_pointer();
                    (*tracker).active_voxels.remove(
                        ((patch.get_z() * 16 + patch.get_y()) * 16 + patch.get_x()) as usize,
                    );

                    push_gas_out(
                        &mut world.trackers,
                        x,
                        y,
                        z,
                        patch.get_x(),
                        patch.get_y(),
                        patch.get_z(),
                        (*gas.0).clone(),
                        &mut gradients,
                    );
                }

                existing.set_is_atmosphere(patch.get_is_atmosphere());
                existing.set_occlusion_mask(patch.get_occlusion_mask());
                existing.set_packed_volume(patch.get_volume());

                (*tracker).set_voxel(patch.get_x(), patch.get_y(), patch.get_z(), existing);
            }
        }
    }

    pub fn tick_ebs(
        &self,
        ebs_x: i32,
        ebs_y: i32,
        ebs_z: i32,
        mut gradients: Option<&mut GradientBuffer>,
    ) {
        let world = unsafe { &mut *self.world };

        let tracker: *mut EBSGasTracker = match world.trackers.get_mut(&(ebs_x, ebs_y, ebs_z)) {
            Some(x) => &mut **x,
            None => panic!("Expected {ebs_x},{ebs_y},{ebs_z} to be valid EBSGasTracker"),
        };

        unsafe {
            for i in (*tracker).active_voxels.iter() {
                let x = (i % 16) as u32;
                let y = ((i / 16) % 16) as u32;
                let z = ((i / 256) % 16) as u32;

                let primary = (*tracker).get_voxel(x, y, z);

                for dir in &Direction::VALID {
                    if (primary.get_occlusion_mask() & dir.flag()) != 0 {
                        continue;
                    }

                    // We don't want to check half of the adjacent voxels because they'll likely call .mix on the
                    // current voxel.
                    // The only case where we want to call .mix on these voxels is if they're WORLD_ATMOSPHERE voxels,
                    // because those voxels don't tick.
                    let skippable = match dir {
                        Direction::Down | Direction::South | Direction::West => true,
                        Direction::Up | Direction::North | Direction::East => false,
                    };

                    let (dx, dy, dz) = dir.offset();
                    let x2 = x as i32 + dx;
                    let y2 = y as i32 + dy;
                    let z2 = z as i32 + dz;

                    let (key, lx, ly, lz) = resolve_tracker(ebs_x, ebs_y, ebs_z, x2, y2, z2);

                    let secondary_tracker = match world.trackers.get_mut(&key) {
                        Some(t) => t,
                        None => continue,
                    };

                    let secondary = secondary_tracker.get_voxel(lx, ly, lz);

                    if secondary.is_fully_occluded() {
                        continue;
                    }

                    if (secondary.get_occlusion_mask() & dir.opposite().flag()) != 0 {
                        continue;
                    }

                    if skippable && !secondary.get_is_atmosphere() {
                        continue;
                    }

                    let mut primary_gas = world.get_gasses(
                        ebs_x * 16 + x as i32,
                        ebs_y * 16 + y as i32,
                        ebs_z * 16 + z as i32,
                    );
                    let mut secondary_gas = world.get_gasses(
                        key.0 * 16 + lx as i32,
                        key.1 * 16 + ly as i32,
                        key.2 * 16 + lz as i32,
                    );

                    let moved = mix(
                        &mut primary_gas,
                        &mut secondary_gas,
                        primary.get_volume(),
                        secondary.get_volume(),
                        0f32,
                        &world.gasses,
                    );

                    if moved > 0.1
                        && let Some(gradients) = &mut gradients
                    {
                        gradients.add_gradient(
                            x,
                            y,
                            z,
                            dir.offset().0 as f32 * moved,
                            dir.offset().1 as f32 * moved,
                            dir.offset().2 as f32 * moved,
                        );
                    }
                }
            }
        }
    }
}
