use core::panic;
use std::{
    collections::HashMap,
    fmt::{Debug, Display},
    hash::{DefaultHasher, Hash, Hasher},
    mem::MaybeUninit,
    ops::{Deref, DerefMut},
    pin::{Pin, UnsafePinned},
    simd::{cmp::SimdPartialEq, f32x4, num::SimdFloat, u32x4},
    sync::Arc,
};

use bit_set::BitSet;
use jni::{JNIEnv, objects::JPrimitiveArray, sys::jsize};
use jni_export::bit_struct;
use num::{Num, NumCast, Signed};
use oxicode::{
    Decode, Encode,
    checksum::{verify_checksum, wrap_with_checksum},
    compression::{Compression, compress, decompress},
    config,
    de::Decoder,
    decode_from_slice, decode_from_slice_with_config,
    enc::Encoder,
    encode_to_vec, encode_to_vec_with_config,
};
use smallvec::SmallVec;

use crate::{
    array_3d::{Array3D, OffsetArray3D},
    simple_sparse_set::SimpleSparseSet,
    sparse_set::{Handle, SparseSet},
};

/// Voxel world coordinates (may be any value).
type WC = i32;
/// Voxel EBS coordinates (may be 0..=15).
type EC = u32;

const FULLY_OCCLUDED: u32 = 0b11_1111;
const WAKE_THRESHOLD: f32 = 0.01; // mols; flow below this is considered negligible

pub fn map<T: Num + Copy>(x: T, in_min: T, in_max: T, out_min: T, out_max: T) -> T {
    (x - in_min) * (out_max - out_min) / (in_max - in_min) + out_min
}

bit_struct! {
    pub struct Voxel: u32 {
        gas_pointer: usize [0..12],
        has_gas_pointer: bool [12],
        is_atmosphere: bool [13],
        occlusion_mask: u32 [14..20],
        packed_volume: u32 [20..24],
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

impl Display for Voxel {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        Debug::fmt(&self, f)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
#[repr(transparent)]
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

#[derive(Debug, Clone, PartialEq)]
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
    fn get_total_amount(&self) -> f32;
    fn get_energy(&self) -> f32;
    fn get_total_heat_capacity(&self, gas_data: &[GasData]) -> f32;

    fn get_contents(&self) -> Vec<GasStack>;

    fn to_gas_list(&self) -> GasList {
        let contents = self.get_contents();

        GasList::from_slice(self.get_energy(), &contents[..])
    }

    fn add_energy(&mut self, energy: f32);

    /// Adds `amount` mols of `gas`.
    fn add(&mut self, gas: GasId, amount: f32);

    /// Moves all contents into `other`, clearing `self`.
    fn eject_all(&mut self, other: &mut impl IGasList) -> f32;

    /// Moves `ratio` of each stack into `other`.
    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32) -> f32;
}

unsafe fn transmute_slice<'a, A, B>(slice: &'a [A]) -> &'a [B] {
    let byte_len = slice.len() * size_of::<A>();

    unsafe { std::slice::from_raw_parts(slice.as_ptr() as *const B, byte_len / size_of::<B>()) }
}

unsafe fn transmute_slice_mut<'a, A, B>(slice: &'a mut [A]) -> &'a mut [B] {
    let byte_len = slice.len() * size_of::<A>();

    unsafe { std::slice::from_raw_parts_mut(slice.as_ptr() as *mut B, byte_len / size_of::<B>()) }
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct GasList {
    pub gasses: u32x4,
    pub amounts: f32x4,
    pub contents: Option<Vec<GasStack>>,
    pub energy: f32,
}

impl GasList {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn from_slice(energy: f32, gasses: &[GasStack]) -> Self {
        let mut list = GasList::new();
        list.energy = energy;

        for stack in gasses {
            list.add(stack.gas, stack.amount);
        }

        list
    }

    pub unsafe fn from_buffer(buffer: &[u32]) -> Self {
        let mut energy = f32::from_bits(buffer[0]);

        if energy.is_nan() {
            energy = 0f32;
        }

        let buffer = unsafe { transmute_slice::<_, GasStack>(&buffer[1..]) };

        let mut gasses = u32x4::default();
        let mut amounts = f32x4::default();
        let mut contents = None;

        for i in 0..buffer.len() {
            let stack = &buffer[i];

            if stack.amount.is_nan() {
                continue;
            }

            if i > 3 {
                if contents.is_none() {
                    contents = Some(Vec::new());
                }

                contents.as_mut().unwrap().push(stack.clone());
            } else {
                gasses[i] = stack.gas.into();
                amounts[i] = stack.amount;
            }
        }

        Self {
            gasses,
            amounts,
            contents,
            energy,
        }
    }

    pub fn to_buffer(&self) -> Vec<u32> {
        let mut out = Vec::new();

        out.push(f32::to_bits(self.energy));

        for i in 0..4 {
            let id = self.gasses[i];

            if id == 0 {
                continue;
            }

            out.push(id);
            out.push(f32::to_bits(self.amounts[i]));
        }

        if let Some(contents) = self.contents.as_deref() {
            for stack in contents {
                out.push(stack.gas.into());
                out.push(f32::to_bits(stack.amount));
            }
        }

        out
    }
}

impl IGasList for GasList {
    #[inline]
    fn get_total_amount(&self) -> f32 {
        let mut amount = self.amounts.reduce_sum();

        if let Some(heap) = self.contents.as_ref() {
            amount += heap.iter().map(|s| s.amount).sum::<f32>();
        }

        amount
    }

    #[inline]
    fn get_energy(&self) -> f32 {
        self.energy
    }

    #[inline]
    fn get_total_heat_capacity(&self, gas_data: &[GasData]) -> f32 {
        let mut heat_cap = 0f32;

        for i in 0..4 {
            let gas = self.gasses[i];

            if gas > 0 {
                let amount = self.amounts[i];

                if let Some(data) = gas_data.get(gas as usize) {
                    heat_cap += amount * data.specific_heat_capacity * data.molar_weight;
                }
            }
        }

        if let Some(contents) = self.contents.as_ref() {
            for stack in contents {
                if let Some(data) = gas_data.get(*stack.gas as usize) {
                    heat_cap += stack.amount * data.specific_heat_capacity * data.molar_weight;
                }
            }
        }

        heat_cap
    }

    fn get_contents(&self) -> Vec<GasStack> {
        let mut out = Vec::new();

        for i in 0..4 {
            let gas = self.gasses[i];

            if gas > 0 {
                let amount = self.amounts[i];

                out.push(GasStack {
                    gas: gas.into(),
                    amount,
                });
            }
        }

        if let Some(contents) = self.contents.as_ref() {
            out.extend(contents.iter().cloned());
        }

        out
    }

    #[inline]
    fn add_energy(&mut self, energy: f32) {
        self.energy += energy;
    }

    #[inline]
    fn add(&mut self, gas: GasId, amount: f32) {
        let mask = self.gasses.simd_eq(u32x4::splat(gas.into()));

        let simd: u32 = mask.to_bitmask().trailing_zeros();

        if simd <= 3 {
            self.amounts[simd as usize] += amount;
            return;
        }

        if let Some(contents) = self.contents.as_mut() {
            for stack in contents.iter_mut() {
                if stack.gas == gas {
                    stack.amount += amount;
                    return;
                }
            }
        }

        let mask = self.gasses.simd_eq(u32x4::splat(0));

        let simd = mask.to_bitmask().trailing_zeros();

        if simd <= 3 {
            self.gasses[simd as usize] = gas.into();
            self.amounts[simd as usize] = amount;
            return;
        }

        self.contents
            .get_or_insert_default()
            .push(GasStack { gas, amount });
    }

    /// Moves all contents into `other`, clearing `self`. Distributes energy
    /// proportionally to mols, matching GasList.ejectAll.
    fn eject_all(&mut self, other: &mut impl IGasList) -> f32 {
        let mut moved = 0f32;

        for i in 0..4 {
            let gas = self.gasses[i];

            if gas > 0 {
                let amount = self.amounts[i];

                other.add(gas.into(), amount);
                moved += amount;
            }
        }

        if let Some(contents) = self.contents.as_mut() {
            for i in 0..contents.len() {
                let gas = contents[i].gas;
                let amount = contents[i].amount;
                other.add(gas, amount);
                moved += amount;
            }
        }

        other.add_energy(self.energy);

        self.energy = 0f32;
        self.gasses = Default::default();
        self.amounts = Default::default();
        self.contents = None;

        moved
    }

    /// Moves `ratio` of each gas stack into `other`, matching GasList.ejectRatio.
    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32) -> f32 {
        let n_total = self.get_total_amount();
        let e_per_mol = if n_total > 0.0 {
            self.energy / n_total
        } else {
            0.0
        };

        let mut moved = 0f32;

        for i in 0..4 {
            let gas = self.gasses[i];

            if gas > 0 {
                let xfer = self.amounts[i] * ratio;
                self.amounts[i] -= xfer;

                other.add(gas.into(), xfer);

                moved += xfer;
            }
        }

        if let Some(contents) = self.contents.as_mut() {
            for stack in contents {
                let xfer = stack.amount * ratio;
                stack.amount -= xfer;

                other.add(stack.gas, xfer);

                moved += xfer;
            }
        }

        // Equivalent to summing (e_per_mol * xfer_i) inside the loop.
        let e_xfer = e_per_mol * moved;
        other.add_energy(e_xfer);
        self.energy -= e_xfer;

        moved
    }
}

impl Encode for GasList {
    fn encode<E: oxicode::enc::Encoder>(&self, encoder: &mut E) -> Result<(), oxicode::Error> {
        let data = self.to_buffer();

        data.encode(encoder)
    }
}

impl Decode for GasList {
    fn decode<D: Decoder<Context = ()>>(decoder: &mut D) -> Result<Self, oxicode::Error> {
        let data = Vec::<u32>::decode(decoder)?;

        unsafe { Ok(Self::from_buffer(&data[..])) }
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

        self.list.add(gas, mols);

        self.list.add_energy(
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

/// Exchanges gas between two buffers according to their pressure difference,
/// matching GasList.mix. Returns the signed moles transferred: positive means
/// A → B, negative means B → A.
///
/// `gas_data` provides molar weight and specific heat capacity indexed by GasId.
pub fn mix(
    a: &mut GasBuffer,
    b: &mut GasBuffer,
    volume_a: f32,
    volume_b: f32,
    pressure_bias: f32,
    check_valve: bool,
    gas_data: &[GasData],
) -> f32 {
    if matches!(a, GasBuffer::Empty(_)) || matches!(b, GasBuffer::Empty(_)) {
        return 0f32;
    }

    const DEFAULT_TEMPERATURE: f32 = 293.0; // K, fallback for empty/unheated voxels
    const R: f32 = 8.314; // J/(mol·K)

    // --- Compute pressure for each side ---

    let mols_a = a.get_total_amount();
    let heat_cap_a = a.get_total_heat_capacity(gas_data);
    let energy_a = a.get_energy();

    let mols_b = b.get_total_amount();
    let heat_cap_b = b.get_total_heat_capacity(gas_data);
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

    if check_valve && pressure_a < pressure_b {
        return 0.0;
    }

    // frac is derived so there is no pressure overshoot after the transfer.
    let frac = delta_p.abs() / (total_p * 2.0);

    // pv = nRT

    if delta_p > 0.0 {
        // --- Flow: A → B ---
        a.eject_ratio(b, frac)
    } else {
        // --- Flow: B → A --- (negative = opposite direction)
        -b.eject_ratio(a, frac)
    }
}

/// A gas list that acts as an infinite, immutable reservoir.
/// All write operations are no-ops; reads and `eject_ratio` delegate to the
/// inner `base` without modifying it. Matches Java's `FixedGasList`.
#[derive(Debug, Clone)]
pub struct FixedGasList {
    pub contents: SmallVec<[GasStack; 8]>,
    pub energy: f32,
    pub total_amount: f32,
    pub total_heat_capacity: f32,
}

impl FixedGasList {
    pub fn new(base: GasList, gas_data: &[GasData]) -> Self {
        Self {
            contents: base.get_contents().into_iter().collect(),
            energy: base.get_energy(),
            total_amount: base.get_total_amount(),
            total_heat_capacity: base.get_total_heat_capacity(gas_data),
        }
    }
}

impl IGasList for FixedGasList {
    #[inline]
    fn get_total_amount(&self) -> f32 {
        self.total_amount
    }

    #[inline]
    fn get_energy(&self) -> f32 {
        self.energy
    }

    #[inline]
    fn get_total_heat_capacity(&self, _gas_data: &[GasData]) -> f32 {
        self.total_heat_capacity
    }

    #[inline]
    fn get_contents(&self) -> Vec<GasStack> {
        self.contents.to_vec()
    }

    #[inline]
    fn add_energy(&mut self, _energy: f32) {}

    /// No-op: the reservoir composition never changes.
    #[inline]
    fn add(&mut self, _gas: GasId, _amount: f32) {}

    /// No-op: the reservoir cannot be emptied.
    fn eject_all(&mut self, other: &mut impl IGasList) -> f32 {
        for stack in &self.contents {
            other.add(stack.gas, stack.amount);
        }

        other.add_energy(self.energy);

        self.total_amount
    }

    /// Donates `ratio` of each base stack to `other` without modifying `self`.
    /// Matches FixedGasList.ejectRatio: an infinite source that never depletes.
    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32) -> f32 {
        for stack in &self.contents {
            other.add(stack.gas, stack.amount * ratio);
        }

        other.add_energy(self.energy * ratio);

        self.total_amount * ratio
    }
}

#[derive(Debug)]
pub struct EmptyGasList;

impl IGasList for EmptyGasList {
    #[inline]
    fn get_total_amount(&self) -> f32 {
        0f32
    }

    #[inline]
    fn get_energy(&self) -> f32 {
        0f32
    }

    #[inline]
    fn get_total_heat_capacity(&self, _gas_data: &[GasData]) -> f32 {
        0f32
    }

    fn get_contents(&self) -> Vec<GasStack> {
        Vec::new()
    }

    fn add_energy(&mut self, _energy: f32) {}

    #[inline]
    fn add(&mut self, _gas: GasId, _amount: f32) {}

    #[inline]
    fn eject_all(&mut self, _other: &mut impl IGasList) -> f32 {
        0f32
    }

    #[inline]
    fn eject_ratio(&mut self, _other: &mut impl IGasList, _ratio: f32) -> f32 {
        0f32
    }
}

pub enum GasBuffer {
    Empty(EmptyGasList),
    Voxel(*mut GasList),
    World(*const FixedGasList),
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
    #[inline]
    fn get_total_amount(&self) -> f32 {
        match self {
            GasBuffer::Empty(_) => 0f32,
            GasBuffer::Voxel(l) => unsafe { (**l).get_total_amount() },
            GasBuffer::World(l) => unsafe { (**l).get_total_amount() },
        }
    }

    #[inline]
    fn get_energy(&self) -> f32 {
        match self {
            GasBuffer::Empty(_) => 0f32,
            GasBuffer::Voxel(l) => unsafe { (**l).get_energy() },
            GasBuffer::World(l) => unsafe { (**l).get_energy() },
        }
    }

    #[inline]
    fn get_total_heat_capacity(&self, gas_data: &[GasData]) -> f32 {
        match self {
            GasBuffer::Empty(_) => 0f32,
            GasBuffer::Voxel(l) => unsafe { (**l).get_total_heat_capacity(gas_data) },
            GasBuffer::World(l) => unsafe { (**l).get_total_heat_capacity(gas_data) },
        }
    }

    fn get_contents(&self) -> Vec<GasStack> {
        match self {
            GasBuffer::Empty(_) => Vec::new(),
            GasBuffer::Voxel(l) => unsafe { (**l).get_contents() },
            GasBuffer::World(l) => unsafe { (**l).get_contents() },
        }
    }

    #[inline]
    fn add_energy(&mut self, energy: f32) {
        match self {
            GasBuffer::Empty(_) => {}
            GasBuffer::Voxel(l) => unsafe { (**l).add_energy(energy) },
            GasBuffer::World(_) => {}
        }
    }

    #[inline]
    fn add(&mut self, gas: GasId, amount: f32) {
        match self {
            GasBuffer::Empty(_) => {}
            GasBuffer::Voxel(l) => unsafe { (**l).add(gas, amount) },
            GasBuffer::World(_) => {}
        }
    }

    fn eject_all(&mut self, other: &mut impl IGasList) -> f32 {
        match self {
            GasBuffer::Empty(_) => 0f32,
            GasBuffer::Voxel(l) => unsafe { (**l).eject_all(other) },
            GasBuffer::World(l) => unsafe {
                // pretend the FixedGasList is mut even though it isn't, because this call never modifies the list
                (*l.cast_mut()).eject_all(other)
            },
        }
    }

    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32) -> f32 {
        match self {
            GasBuffer::Empty(_) => 0f32,
            GasBuffer::Voxel(l) => unsafe { (**l).eject_ratio(other, ratio) },
            GasBuffer::World(l) => unsafe {
                // pretend the FixedGasList is mut even though it isn't, because this call never modifies the list
                (*l.cast_mut()).eject_ratio(other, ratio)
            },
        }
    }
}

/// The six axis-aligned directions, mirroring ForgeDirection's VALID_DIRECTIONS.
/// Ordinals match ForgeDirection: Down=0, Up=1, North=2, South=3, West=4, East=5,
/// so `flag()` values are identical to ForgeDirection.flag.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Direction {
    Down = 0,
    Up = 1,
    North = 2,
    South = 3,
    West = 4,
    East = 5,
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

    pub fn ordinal(self) -> usize {
        self as usize
    }

    pub fn from_offset<T: Num + Signed + NumCast>(x: T, y: T, z: T) -> Option<Direction> {
        match (
            x.to_i32().unwrap(),
            y.to_i32().unwrap(),
            z.to_i32().unwrap(),
        ) {
            (0, -1, 0) => Some(Direction::Down),
            (0, 1, 0) => Some(Direction::Up),
            (0, 0, -1) => Some(Direction::North),
            (0, 0, 1) => Some(Direction::South),
            (-1, 0, 0) => Some(Direction::West),
            (1, 0, 0) => Some(Direction::East),
            _ => None,
        }
    }
}

#[derive(Debug)]
pub struct EBSGasTracker {
    pub x: i32,
    pub y: i32,
    pub z: i32,

    pub neighbours: OffsetArray3D<Option<Handle>, 3, -1>,

    pub voxels: Array3D<Voxel, 16>,
    pub active_voxels: BitSet,
    pub updated_voxels: BitSet,
    pub gasses: SimpleSparseSet<UnsafePinned<GasList>>,
}

type PinnedTracker = UnsafePinned<EBSGasTracker>;

impl EBSGasTracker {
    pub fn new(x: i32, y: i32, z: i32) -> Self {
        Self {
            x,
            y,
            z,
            neighbours: OffsetArray3D::new(),
            voxels: Array3D::new(),
            active_voxels: BitSet::new(),
            updated_voxels: BitSet::new(),
            gasses: SimpleSparseSet::new(),
        }
    }

    fn wake(&mut self, x: u32, y: u32, z: u32) {
        let i = ((z * 16 + y) * 16 + x) as usize;
        if self.active_voxels.contains(i) {
            self.updated_voxels.insert(i);
        }
    }

    /// Wakes `(x,y,z)` and all in-EBS face-adjacent neighbors.
    pub fn wake_and_neighbors(&mut self, x: u32, y: u32, z: u32) {
        self.wake(x, y, z);
        for dir in Direction::VALID {
            let (dx, dy, dz) = dir.offset();
            let x2 = x as i32 + dx;
            let y2 = y as i32 + dy;
            let z2 = z as i32 + dz;
            if x2 >= 0 && x2 < 16 && y2 >= 0 && y2 < 16 && z2 >= 0 && z2 < 16 {
                self.wake(x2 as u32, y2 as u32, z2 as u32);
            }
        }
    }

    /// Wakes all active voxels on the given face (used for cross-EBS propagation).
    pub fn wake_face(&mut self, dir: Direction) {
        for a in 0..16u32 {
            for b in 0..16u32 {
                let (x, y, z) = match dir {
                    Direction::Down => (a, 0, b),
                    Direction::Up => (a, 15, b),
                    Direction::North => (a, b, 0),
                    Direction::South => (a, b, 15),
                    Direction::West => (0, a, b),
                    Direction::East => (15, a, b),
                };
                self.wake(x, y, z);
            }
        }
    }

    pub fn get_relative(&self, dx: i32, dy: i32, dz: i32) -> Option<Handle> {
        Some(
            *(self
                .neighbours
                .get(dx as isize, dy as isize, dz as isize)
                .as_ref()?),
        )
    }

    pub fn get_voxel(&self, x: u32, y: u32, z: u32) -> Voxel {
        *self.voxels.get(x as usize, y as usize, z as usize)
    }

    pub fn set_voxel(&mut self, x: u32, y: u32, z: u32, voxel: Voxel) {
        self.voxels.set(x as usize, y as usize, z as usize, voxel);
    }

    pub fn patch(
        &mut self,
        world: &mut GasWorld,
        patches: &[VoxelPatch],
        mut gradients: Option<&mut GradientBuffer>,
    ) {
        for patch in patches {
            let mut existing = self.get_voxel(patch.get_x(), patch.get_y(), patch.get_z());

            let voxel_idx = ((patch.get_z() * 16 + patch.get_y()) * 16 + patch.get_x()) as usize;

            if !existing.get_has_gas_pointer() && patch.needs_gas_buffer() {
                let pointer = self.gasses.insert(UnsafePinned::new(GasList::new()));

                existing.set_gas_pointer(pointer);
                existing.set_has_gas_pointer(true);

                self.active_voxels.insert(voxel_idx);
                self.updated_voxels.insert(voxel_idx);
            } else if existing.get_has_gas_pointer() && !patch.needs_gas_buffer() {
                let gas = self.gasses.remove(existing.get_gas_pointer() as usize);
                existing.clear_gas_pointer();
                self.active_voxels.remove(voxel_idx);
                self.updated_voxels.remove(voxel_idx);

                push_gas_out(
                    &mut world.trackers,
                    self,
                    patch.get_x(),
                    patch.get_y(),
                    patch.get_z(),
                    unsafe { &*gas.get() }.clone(),
                    &mut gradients,
                );
            }

            existing.set_is_atmosphere(patch.get_is_atmosphere());
            existing.set_occlusion_mask(patch.get_occlusion_mask());
            existing.set_packed_volume(patch.get_volume());

            self.set_voxel(patch.get_x(), patch.get_y(), patch.get_z(), existing);
            self.wake_and_neighbors(patch.get_x(), patch.get_y(), patch.get_z());
        }
    }
}

pub struct GasWorld {
    pub gasses: Arc<Vec<GasData>>,
    pub atmosphere: Pin<Box<FixedGasList>>,
    pub tracker_ids: HashMap<(i32, i32, i32), Handle>,
    pub trackers: SparseSet<PinnedTracker>,
}

impl GasWorld {
    #[inline]
    pub fn get_tracker_and_voxel(
        &self,
        x: i32,
        y: i32,
        z: i32,
    ) -> Option<(*mut EBSGasTracker, Voxel)> {
        let tracker = self.tracker_ids.get(&(x >> 4, y >> 4, z >> 4))?;

        let tracker = self.trackers.get(*tracker)?;
        let tracker = tracker.get();

        let voxel =
            unsafe { &*tracker }.get_voxel((x & 0xF) as u32, (y & 0xF) as u32, (z & 0xF) as u32);

        Some((tracker, voxel))
    }

    pub fn get_voxel(&self, x: i32, y: i32, z: i32) -> Voxel {
        self.tracker_ids
            .get(&(x >> 4, y >> 4, z >> 4))
            .and_then(|t| self.trackers.get(*t))
            .map(|t| {
                unsafe { &*t.get() }.get_voxel((x & 0xF) as u32, (y & 0xF) as u32, (z & 0xF) as u32)
            })
            .unwrap_or_default()
    }

    #[inline]
    pub fn get_gasses_fast(&self, tracker: &mut EBSGasTracker, voxel: Voxel) -> GasBuffer {
        if voxel.get_is_atmosphere() {
            GasBuffer::World(&*self.atmosphere)
        } else if voxel.is_fully_occluded() || !voxel.get_has_gas_pointer() {
            GasBuffer::Empty(EmptyGasList)
        } else {
            let gasses = tracker
                .gasses
                .get_mut(voxel.get_gas_pointer())
                .expect("gas pointer to be valid");

            GasBuffer::Voxel(gasses.get())
        }
    }

    pub fn get_gasses(&self, x: i32, y: i32, z: i32) -> GasBuffer {
        let (tracker, voxel) = match self.get_tracker_and_voxel(x, y, z) {
            Some(x) => x,
            None => {
                return GasBuffer::Empty(EmptyGasList);
            }
        };

        self.get_gasses_fast(unsafe { &mut *tracker }, voxel)
    }
}

#[derive(Debug, Clone, Default)]
pub struct GasData {
    pub molar_weight: f32,
    pub specific_heat_capacity: f32,
}

bit_struct! {
    pub struct Gradient: u32 {
        x: u32 [0..4],
        y: u32 [4..8],
        z: u32 [8..12],
        /// -16 to 15
        dx: u32 [12..17],
        /// -16 to 15
        dy: u32 [17..22],
        /// -16 to 15
        dz: u32 [22..27],
    }
}

impl Gradient {
    pub fn set_deltas(&mut self, dx: f32, dy: f32, dz: f32) {
        self.set_dx((((dx * 16f32).clamp(-16f32, 15f32) as i32) + 16) as u32);
        self.set_dy((((dy * 16f32).clamp(-16f32, 15f32) as i32) + 16) as u32);
        self.set_dz((((dz * 16f32).clamp(-16f32, 15f32) as i32) + 16) as u32);
    }
}

pub struct GradientBuffer {
    pub gradients: Vec<Gradient>,
}

impl GradientBuffer {
    pub fn new() -> Self {
        Self {
            gradients: Vec::new(),
        }
    }

    pub fn add_gradient(&mut self, x: u32, y: u32, z: u32, dx: f32, dy: f32, dz: f32) {
        let mut grad = Gradient::default();

        grad.set_x(x);
        grad.set_y(y);
        grad.set_z(z);
        grad.set_deltas(dx, dy, dz);

        self.gradients.push(grad);
    }

    pub fn as_byte_array<'local>(&self, env: &JNIEnv<'local>) -> JPrimitiveArray<'local, i8> {
        let ptr = self.gradients.as_ptr().cast::<i8>();
        let byte_len = self.gradients.len() * size_of::<Gradient>();

        let slice = unsafe { std::slice::from_raw_parts(ptr, byte_len) };

        let array = env
            .new_byte_array(byte_len as jsize)
            .expect("array to be constructed");

        env.set_byte_array_region(&array, 0, slice)
            .expect("gradients should upload");

        array
    }
}

/// Gets the voxel (and its tracker) that is adjacent to a voxel within a known EBS
fn get_relative<'a>(
    trackers: &'a mut SparseSet<PinnedTracker>,
    base_tracker: &'a mut EBSGasTracker,
    x: EC,
    y: EC,
    z: EC,
    dir: Direction,
) -> Option<(&'a mut EBSGasTracker, Voxel)> {
    let (dx, dy, dz) = dir.offset();
    let x2 = x as i32 + dx;
    let y2 = y as i32 + dy;
    let z2 = z as i32 + dz;

    let ex2 = x2 >> 4;
    let ey2 = y2 >> 4;
    let ez2 = z2 >> 4;

    let adjacent: &mut EBSGasTracker = if ex2 == 0 && ey2 == 0 && ez2 == 0 {
        base_tracker
    } else {
        let adj_handle = base_tracker.get_relative(ex2, ey2, ez2)?;
        let adj = trackers.get_pointer_mut(adj_handle)?;

        unsafe { &mut *UnsafePinned::raw_get_mut(adj) }
    };

    let secondary = adjacent.get_voxel((x2 & 0xF) as u32, (y2 & 0xF) as u32, (z2 & 0xF) as u32);

    Some((adjacent, secondary))
}

/// Ejects all gas from `gas` into the open adjacent voxels, distributing it
/// proportionally among them. Matches EBSGasTracker.pushGasOut.
///
/// `gas` must already have been removed from the tracker's gas buffer before
/// calling this (matching the Java call site).
pub fn push_gas_out(
    trackers: &mut SparseSet<PinnedTracker>,
    ebs: *mut EBSGasTracker,
    x: EC,
    y: EC,
    z: EC,
    mut gas: GasList,
    gradients: &mut Option<&mut GradientBuffer>,
) {
    // --- Pass 1: find which adjacent voxels can accept gas ---

    let ebs = unsafe { &mut *ebs };

    let occlusion_mask = ebs.get_voxel(x, y, z).get_occlusion_mask();

    let mut presence: u32 = 0;

    for &dir in &Direction::VALID {
        if (occlusion_mask as u32 & dir.flag()) != 0 {
            continue;
        }

        let (_, adj_voxel) = match get_relative(trackers, ebs, x, y, z, dir) {
            Some(t) => t,
            None => {
                continue;
            }
        };

        if adj_voxel.is_fully_occluded() {
            continue;
        }

        if (adj_voxel.get_occlusion_mask() & dir.opposite().flag()) != 0 {
            continue;
        }

        // Only non-atmosphere voxels with an allocated gas list can receive gas.
        if adj_voxel.get_is_atmosphere() || !adj_voxel.get_has_gas_pointer() {
            continue;
        }

        presence |= dir.flag();
    }

    if presence == 0 {
        return;
    }

    let total_amount_fraction = gas.get_total_amount() / presence.count_ones() as f32;

    // --- Pass 2: distribute gas into the open adjacent voxels ---

    for &dir in &Direction::VALID {
        if presence & dir.flag() == 0 {
            continue;
        }

        let (adj_tracker, adj_voxel) = match get_relative(trackers, ebs, x, y, z, dir) {
            Some(t) => t,
            None => {
                continue;
            }
        };

        let secondary_gas = match adj_tracker.gasses.get_mut(adj_voxel.get_gas_pointer()) {
            Some(g) => unsafe { &mut *g.get() },
            None => continue,
        };

        let remaining = presence.count_ones();

        if remaining == 1 {
            gas.eject_all(secondary_gas);
        } else {
            gas.eject_ratio(secondary_gas, 1.0 / remaining as f32);
        }

        let (dx, dy, dz) = dir.offset();
        adj_tracker.wake_and_neighbors(
            ((x as i32 + dx) & 0xF) as u32,
            ((y as i32 + dy) & 0xF) as u32,
            ((z as i32 + dz) & 0xF) as u32,
        );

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

        if presence == 0 {
            break;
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
        is_atmosphere: bool [12],
        occlusion_mask: u32 [13..20],
        volume: u32 [20..24],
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
            atmosphere: Box::pin(atmosphere),
            tracker_ids: HashMap::new(),
            trackers: SparseSet::new(),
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

    pub fn add_ebs(&mut self, x: i32, y: i32, z: i32) -> Handle {
        unsafe {
            let handle = (*self.world)
                .trackers
                .insert(UnsafePinned::new(EBSGasTracker::new(x, y, z)));

            (*self.world).tracker_ids.insert((x, y, z), handle);

            let tracker =
                &mut *UnsafePinned::raw_get_mut(self.trackers.get_pointer_mut(handle).unwrap());

            for dx in -1..=1 {
                for dy in -1..=1 {
                    for dz in -1..=1 {
                        if let Some(neighbour) =
                            self.tracker_ids.get(&(x + dx, y + dy, z + dz)).cloned()
                        {
                            if let Some(adj_tracker) = self.trackers.get_mut(neighbour) {
                                tracker.neighbours.set(
                                    dx as isize,
                                    dy as isize,
                                    dz as isize,
                                    Some(neighbour),
                                );

                                (*adj_tracker.get()).neighbours.set(
                                    -dx as isize,
                                    -dy as isize,
                                    -dz as isize,
                                    Some(handle),
                                );
                            }
                        }
                    }
                }
            }

            handle
        }
    }

    pub fn remove_ebs(&mut self, ebs: Handle) {
        unsafe {
            let tracker = match (*self.world).trackers.remove(ebs) {
                Some(t) => t.into_inner(),
                None => {
                    return;
                }
            };

            let x = tracker.x;
            let y = tracker.y;
            let z = tracker.z;

            for dx in -1..=1 {
                for dy in -1..=1 {
                    for dz in -1..=1 {
                        if let Some(neighbour) =
                            self.tracker_ids.get(&(x + dx, y + dy, z + dz)).cloned()
                        {
                            if let Some(adj_tracker) = self.trackers.get_mut(neighbour) {
                                (*adj_tracker.get()).neighbours.set(
                                    -dx as isize,
                                    -dy as isize,
                                    -dz as isize,
                                    None,
                                );
                            }
                        }
                    }
                }
            }
        }
    }

    pub fn patch_ebs(
        &self,
        ebs: Handle,
        patches: &[VoxelPatch],
        gradients: Option<&mut GradientBuffer>,
    ) {
        let world = unsafe { &mut *self.world };

        let tracker: *mut EBSGasTracker = match world.trackers.get_mut(ebs) {
            Some(t) => UnsafePinned::raw_get_mut(t),
            None => {
                panic!("Expected {ebs:?} to be valid EBS handle");
            }
        };

        unsafe {
            (*tracker).patch(world, patches, gradients);
        }
    }

    pub fn tick_ebs(&mut self, ebs: Handle, mut gradients: Option<&mut GradientBuffer>) {
        let world = unsafe { &mut *self.world };

        let tracker: *mut EBSGasTracker = match world.trackers.get_pointer_mut(ebs) {
            Some(t) => UnsafePinned::raw_get_mut(t),
            None => {
                panic!("Expected {ebs:?} to be valid EBS handle");
            }
        };

        unsafe {
            let to_tick = std::mem::take(&mut (*tracker).updated_voxels);

            for i in to_tick.iter() {
                let x = (i & 0xF) as u32;
                let y = ((i >> 4) & 0xF) as u32;
                let z = ((i >> 8) & 0xF) as u32;

                let primary = (*tracker).get_voxel(x, y, z);

                let primary_mask = primary.get_occlusion_mask();
                let primary_volume = primary.get_volume();

                let mut primary_gas = world.get_gasses_fast(&mut *tracker, primary);

                for dir in Direction::VALID {
                    if (primary_mask & dir.flag()) != 0 {
                        continue;
                    }

                    let (adj_tracker, adj_voxel) =
                        match get_relative(&mut self.trackers, &mut *tracker, x, y, z, dir) {
                            Some(t) => t,
                            None => {
                                continue;
                            }
                        };

                    if adj_voxel.is_fully_occluded() {
                        continue;
                    }

                    if (adj_voxel.get_occlusion_mask() & dir.opposite().flag()) != 0 {
                        continue;
                    }

                    let mut secondary_gas = world.get_gasses_fast(adj_tracker, adj_voxel);

                    let moved = mix(
                        &mut primary_gas,
                        &mut secondary_gas,
                        primary_volume,
                        adj_voxel.get_volume(),
                        0f32,
                        false,
                        &world.gasses,
                    );

                    let (dx, dy, dz) = dir.offset();

                    if moved.abs() > WAKE_THRESHOLD {
                        (*tracker).updated_voxels.insert(i);

                        let x2 = x as i32 + dx;
                        let y2 = y as i32 + dy;
                        let z2 = z as i32 + dz;

                        adj_tracker.wake((x2 & 0xF) as u32, (y2 & 0xF) as u32, (z2 & 0xF) as u32);
                    }

                    if moved.abs() > 0.1
                        && let Some(gradients) = &mut gradients
                    {
                        gradients.add_gradient(
                            x,
                            y,
                            z,
                            dx as f32 * moved,
                            dy as f32 * moved,
                            dz as f32 * moved,
                        );
                    }
                }
            }
        }
    }

    pub fn wake_at(&self, x: i32, y: i32, z: i32) {
        let world = unsafe { &mut *self.world };

        if let Some((tracker, _)) = world.get_tracker_and_voxel(x, y, z) {
            let lx = (x & 0xF) as u32;
            let ly = (y & 0xF) as u32;
            let lz = (z & 0xF) as u32;
            unsafe { (*tracker).wake_and_neighbors(lx, ly, lz) };
        }
    }
}

bit_struct! {
    #[derive(Encode, Decode)]
    #[oxicode(transparent)]
    pub struct SavedVoxel: u16 {
        is_atmosphere: bool [0],
        occlusion_mask: u32 [1..7],
        packed_volume: u32 [7..11]
    }
}

bit_struct! {
    #[derive(Encode, Decode)]
    #[oxicode(transparent)]
    pub struct PackedVoxelPos: u16 {
        x: u32 [0..4],
        y: u32 [4..8],
        z: u32 [8..12]
    }
}

pub struct MagicHeader<const H: u32, T>(pub T);

impl<const H: u32, T> Encode for MagicHeader<H, T>
where
    T: Encode,
{
    fn encode<E: Encoder>(&self, encoder: &mut E) -> Result<(), oxicode::Error> {
        u32::encode(&H, encoder)?;

        self.0.encode(encoder)
    }
}

impl<const H: u32, T> Decode for MagicHeader<H, T>
where
    T: Decode,
{
    fn decode<D: Decoder<Context = ()>>(decoder: &mut D) -> Result<Self, oxicode::Error> {
        let header = u32::decode(decoder)?;

        if header != H {
            return Err(oxicode::Error::OwnedCustom {
                message: format!("invalid magic header; expected {H}, but got {header}"),
            });
        }

        Ok(Self(T::decode(decoder)?))
    }
}

pub struct Checked<T>(pub T);

impl<T> Encode for Checked<T>
where
    T: Encode,
{
    fn encode<E: Encoder>(&self, encoder: &mut E) -> Result<(), oxicode::Error> {
        let data = encode_to_vec_with_config(&self.0, *encoder.config())?;

        let wrapped = wrap_with_checksum(&data[..]);

        wrapped.encode(encoder)
    }
}

impl<T> Decode for Checked<T>
where
    T: Decode,
{
    fn decode<D: Decoder<Context = ()>>(decoder: &mut D) -> Result<Self, oxicode::Error> {
        let wrapped = Vec::<u8>::decode(decoder)?;

        let data = verify_checksum(&wrapped[..])?;

        let (value, _len) = decode_from_slice_with_config(&data[..], *decoder.config())?;

        Ok(Self(value))
    }
}

pub struct CompressedLz4<T>(pub T);

impl<T> Encode for CompressedLz4<T>
where
    T: Encode,
{
    fn encode<E: Encoder>(&self, encoder: &mut E) -> Result<(), oxicode::Error> {
        let data = encode_to_vec_with_config(&self.0, *encoder.config())?;

        let wrapped = compress(&data[..], Compression::Lz4)?;

        wrapped.encode(encoder)
    }
}

impl<T> Decode for CompressedLz4<T>
where
    T: Decode,
{
    fn decode<D: Decoder<Context = ()>>(decoder: &mut D) -> Result<Self, oxicode::Error> {
        let wrapped = Vec::<u8>::decode(decoder)?;

        let data = decompress(&wrapped[..])?;

        let (value, _len) = decode_from_slice_with_config(&data[..], *decoder.config())?;

        Ok(Self(value))
    }
}

const EBS_MAGIC: u32 = 0x70564E52;

pub type EBSSaveDataOuter = MagicHeader<EBS_MAGIC, Checked<CompressedLz4<EBSSaveData>>>;

#[derive(Debug, Clone, Encode, Decode)]
pub enum EBSSaveData {
    V1 {
        voxels: [SavedVoxel; 4096],
        gasses: Vec<(PackedVoxelPos, GasList)>,
    },
}

impl GasWorldDaemon {
    pub fn save_ebs(&self, ebs: Handle) -> Vec<u8> {
        let world = unsafe { &*self.world };
        let tracker = match world.trackers.get(ebs) {
            Some(t) => unsafe { &*t.get() },
            None => return Vec::new(),
        };

        let voxel_data: [SavedVoxel; 4096] = tracker
            .voxels
            .data
            .iter()
            .map(|voxel| {
                SavedVoxel::new(
                    voxel.get_is_atmosphere(),
                    voxel.get_occlusion_mask(),
                    voxel.get_packed_volume(),
                )
            })
            .collect::<Vec<_>>()
            .try_into()
            .unwrap();

        let mut gas_entries: Vec<(PackedVoxelPos, GasList)> = Vec::new();

        for z in 0..16u32 {
            for y in 0..16u32 {
                for x in 0..16u32 {
                    let voxel = tracker.get_voxel(x, y, z);

                    if voxel.get_has_gas_pointer() {
                        if let Some(ptr) = tracker.gasses.get(voxel.get_gas_pointer()) {
                            let pos = PackedVoxelPos::new(x, y, z);

                            gas_entries.push((pos, unsafe { &*ptr.get() }.to_gas_list()));
                        }
                    }
                }
            }
        }

        let data = EBSSaveData::V1 {
            voxels: voxel_data.try_into().unwrap(),
            gasses: gas_entries,
        };

        oxicode::encode_bytes(&MagicHeader::<EBS_MAGIC, _>(Checked(CompressedLz4(data)))).unwrap()
    }

    pub fn load_ebs(&self, ebs: Handle, data: &[u8]) {
        let (wrapped, _len) = match decode_from_slice::<EBSSaveDataOuter>(data) {
            Ok(x) => x,
            Err(e) => {
                eprintln!("[pVnRT] load_ebs: load failure {e}");
                return;
            }
        };

        match wrapped.0.0.0 {
            EBSSaveData::V1 { voxels, gasses } => self.load_ebs_v1(ebs, voxels, gasses),
        }
    }

    fn load_ebs_v1(
        &self,
        ebs: Handle,
        voxels: [SavedVoxel; 4096],
        gasses: Vec<(PackedVoxelPos, GasList)>,
    ) {
        let world = unsafe { &mut *self.world };

        let tracker: *mut EBSGasTracker = match world.trackers.get_mut(ebs) {
            Some(t) => UnsafePinned::raw_get_mut(t),
            None => {
                panic!("Expected {ebs:?} to be valid EBS handle");
            }
        };

        let tracker = unsafe { &mut *tracker };

        // Reset all mutable state so we start clean.
        tracker.gasses = SimpleSparseSet::new();
        tracker.active_voxels = BitSet::new();
        tracker.updated_voxels = BitSet::new();

        let mut patches = Vec::<VoxelPatch>::new();

        for (i, data) in voxels.iter().enumerate() {
            let x = i & 0xF;
            let y = (i >> 4) & 0xF;
            let z = (i >> 8) & 0xF;

            patches.push(VoxelPatch::new(
                x as u32,
                y as u32,
                z as u32,
                data.get_is_atmosphere(),
                data.get_occlusion_mask(),
                data.get_packed_volume(),
            ));
        }

        tracker.patch(world, &patches[..], None);

        for (pos, gas) in gasses {
            let voxel = tracker.get_voxel(pos.get_x(), pos.get_y(), pos.get_z());
            if voxel.get_has_gas_pointer() {
                if let Some(ptr) = tracker.gasses.get_mut(voxel.get_gas_pointer()) {
                    unsafe {
                        *ptr.get() = gas;
                    }
                }
            }
        }
    }
}
