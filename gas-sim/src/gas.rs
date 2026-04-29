use core::panic;
use std::{
    collections::HashMap,
    fmt::{Debug, Display},
    iter::Empty,
    ops::{Deref, DerefMut},
    pin::Pin,
    sync::Arc,
};

use bit_set::BitSet;
use jni::{JNIEnv, objects::JPrimitiveArray, sys::jsize};
use jni_export::bit_struct;
use num::Num;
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
    fn get_total_amount(&self) -> f32;
    fn get_energy(&self) -> f32;
    fn get_total_heat_capacity(&self, gas_data: &[GasData]) -> f32;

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
        dbg!(&buffer);

        Self {
            contents: buffer.iter().cloned().collect(),
            energy,
        }
    }

    pub fn to_buffer(&self) -> Vec<u32> {
        let mut out = Vec::new();

        out.push(f32::to_bits(self.energy));

        for stack in self.contents.iter() {
            out.push(stack.gas.0);
            out.push(f32::to_bits(stack.amount));
        }

        dbg!(&out);
        out
    }
}

impl IGasList for GasList {
    #[inline]
    fn get_total_amount(&self) -> f32 {
        self.contents.iter().map(|s| s.amount).sum()
    }

    #[inline]
    fn get_energy(&self) -> f32 {
        self.energy
    }

    #[inline]
    fn get_total_heat_capacity(&self, gas_data: &[GasData]) -> f32 {
        let mut heat_cap = 0.0f32;
        for stack in &self.contents {
            if let Some(data) = gas_data.get(*stack.gas as usize) {
                heat_cap += stack.amount * data.specific_heat_capacity * data.molar_weight;
            }
        }
        heat_cap
    }

    #[inline]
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
        let n_total = self.get_total_amount();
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
        let n_total = self.get_total_amount();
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

    #[inline]
    fn get_contents(&self) -> &[GasStack] {
        &self.contents
    }

    #[inline]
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

    let mut moved = 0.0f32;

    // pv = nRT

    if delta_p > 0.0 {
        // --- Flow: A → B ---
        let energy_density_a = if mols_a > 0.0 { energy_a / mols_a } else { 0.0 };

        let contents: SmallVec<[_; 4]> = a
            .get_contents()
            .iter()
            .map(|s| (s.gas, s.amount * frac))
            .collect();

        for (i, (gas, amount)) in contents.into_iter().enumerate() {
            let e = energy_density_a * amount;
            a.extract(i, amount, e);
            b.add(gas, amount, e);

            moved += amount;
        }
    } else {
        // --- Flow: B → A ---

        let energy_density_b = if mols_b > 0.0 { energy_b / mols_b } else { 0.0 };

        let contents: SmallVec<[_; 4]> = b
            .get_contents()
            .iter()
            .map(|s| (s.gas, s.amount * frac))
            .collect();

        for (i, (gas, amount)) in contents.into_iter().enumerate() {
            let e = energy_density_b * amount;
            b.extract(i, amount, e);
            a.add(gas, amount, e);

            moved -= amount;
        }
    }

    moved
}

#[derive(Debug, Clone)]
pub struct GasListPointer(pub Pin<Box<GasList>>);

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
    pub total_amount: f32,
    pub total_heat_capacity: f32,
}

impl FixedGasList {
    pub fn new(base: GasList, gas_data: &[GasData]) -> Self {
        Self {
            total_amount: base.get_total_amount(),
            total_heat_capacity: base.get_total_heat_capacity(gas_data),
            base,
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
        self.base.energy
    }

    #[inline]
    fn get_total_heat_capacity(&self, _gas_data: &[GasData]) -> f32 {
        self.total_heat_capacity
    }

    /// No-op: the reservoir composition never changes.
    #[inline]
    fn add(&mut self, _gas: GasId, _amount: f32, _energy: f32) {}

    /// No-op: the reservoir cannot be emptied.
    fn eject_all(&mut self, _other: &mut impl IGasList) {}

    /// Donates `ratio` of each base stack to `other` without modifying `self`.
    /// Matches FixedGasList.ejectRatio: an infinite source that never depletes.
    fn eject_ratio(&mut self, other: &mut impl IGasList, ratio: f32) {
        let n_total = self.base.get_total_amount();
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

    #[inline]
    fn get_contents(&self) -> &[GasStack] {
        self.base.get_contents()
    }

    #[inline]
    fn extract(&mut self, _index: usize, _amount: f32, _energy: f32) {}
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

    #[inline]
    fn add(&mut self, _gas: GasId, _amount: f32, _energy: f32) {}

    #[inline]
    fn eject_all(&mut self, _other: &mut impl IGasList) {}

    #[inline]
    fn eject_ratio(&mut self, _other: &mut impl IGasList, _ratio: f32) {}

    #[inline]
    fn iter(&self) -> impl Iterator<Item = &GasStack> {
        Empty::default()
    }

    #[inline]
    fn to_gas_list(&self) -> GasList {
        GasList::default()
    }

    #[inline]
    fn get_contents(&self) -> &[GasStack] {
        &[]
    }

    #[inline]
    fn extract(&mut self, _index: usize, _amount: f32, _energy: f32) {}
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

    #[inline]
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
            GasBuffer::World(l) => {
                Box::new(unsafe { (**l).iter() }) as Box<dyn Iterator<Item = &GasStack>>
            }
        }
    }

    fn to_gas_list(&self) -> GasList {
        match self {
            GasBuffer::Empty(l) => l.to_gas_list(),
            GasBuffer::Voxel(l) => unsafe { (**l).to_gas_list() },
            GasBuffer::World(l) => unsafe { (**l).to_gas_list() },
        }
    }

    #[inline]
    fn get_contents(&self) -> &[GasStack] {
        match self {
            GasBuffer::Empty(l) => l.get_contents(),
            GasBuffer::Voxel(l) => unsafe { (**l).get_contents() },
            GasBuffer::World(l) => unsafe { (**l).get_contents() },
        }
    }

    #[inline]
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
}

#[derive(Debug)]
pub struct EBSGasTracker {
    pub x: i32,
    pub y: i32,
    pub z: i32,

    pub neighbours: OffsetArray3D<Option<Handle>, 3, -1>,

    pub voxels: Array3D<Voxel, 16>,
    pub active_voxels: BitSet,
    pub gasses: SimpleSparseSet<GasListPointer>,
}

type PinnedTracker = Pin<Box<EBSGasTracker>>;

impl EBSGasTracker {
    pub fn new(x: i32, y: i32, z: i32) -> Self {
        Self {
            x,
            y,
            z,
            neighbours: OffsetArray3D::new(),
            voxels: Array3D::new(),
            active_voxels: BitSet::new(),
            gasses: SimpleSparseSet::new(),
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
        let tracker = &**tracker;

        let voxel = tracker.get_voxel((x & 0xF) as u32, (y & 0xF) as u32, (z & 0xF) as u32);

        Some(((tracker as *const EBSGasTracker).cast_mut(), voxel))
    }

    pub fn get_voxel(&self, x: i32, y: i32, z: i32) -> Voxel {
        self.tracker_ids
            .get(&(x >> 4, y >> 4, z >> 4))
            .and_then(|t| self.trackers.get(*t))
            .map(|t| t.get_voxel((x & 0xF) as u32, (y & 0xF) as u32, (z & 0xF) as u32))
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

            let ptr: *mut GasList = &mut **(&mut gasses.0);

            GasBuffer::Voxel(ptr)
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
        dir: usize [12..15],
        magnitude: u32 [15..19],
    }
}

impl Gradient {
    pub fn get_real_dir(&self) -> Direction {
        Direction::VALID[self.get_dir()]
    }

    pub fn set_real_dir(&mut self, dir: Direction) {
        self.set_dir(dir as usize);
    }

    pub fn get_real_magnitude(&self) -> f32 {
        self.get_magnitude() as f32 * 0.25f32
    }

    pub fn set_real_magnitude(&mut self, mag: f32) {
        self.set_magnitude(((mag * 4f32) as u32).clamp(0, 15));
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

    pub fn add_gradient(&mut self, x: u32, y: u32, z: u32, dir: Direction, mag: f32) {
        let mut grad = Gradient::default();

        grad.set_x(x);
        grad.set_y(y);
        grad.set_z(z);

        grad.set_real_dir(dir);

        grad.set_real_magnitude(mag);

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
fn get_relative(
    trackers: &mut SparseSet<PinnedTracker>,
    base_ptr: *mut EBSGasTracker,
    x: EC,
    y: EC,
    z: EC,
    dir: Direction,
) -> Option<(&mut EBSGasTracker, Voxel)> {
    let (dx, dy, dz) = dir.offset();
    let x2 = x as i32 + dx;
    let y2 = y as i32 + dy;
    let z2 = z as i32 + dz;

    let ex2 = x2 >> 4;
    let ey2 = y2 >> 4;
    let ez2 = z2 >> 4;

    let adjacent = if ex2 == 0 && ey2 == 0 && ez2 == 0 {
        unsafe { &mut *base_ptr }
    } else {
        let relative = unsafe { &*base_ptr }.get_relative(ex2, ey2, ez2)?;

        unsafe { &mut *trackers.get_pointer_mut(relative)? }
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

    let occlusion_mask = unsafe { &*ebs }.get_voxel(x, y, z).get_occlusion_mask();

    let mut presence: u32 = 0;

    for &dir in &Direction::VALID {
        if (occlusion_mask as u32 & dir.flag()) != 0 {
            continue;
        }

        let (_adj_tracker, adj_voxel) = match get_relative(trackers, ebs, x, y, z, dir) {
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

        let remaining = presence.count_ones();

        if remaining == 0 {
            break;
        }

        let (adj_tracker, adj_voxel) = match get_relative(trackers, ebs, x, y, z, dir) {
            Some(t) => t,
            None => {
                continue;
            }
        };

        let secondary_gas = match adj_tracker.gasses.get_mut(adj_voxel.get_gas_pointer()) {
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
            grads.add_gradient(x, y, z, dir, total_amount_fraction * 2f32);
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
                .insert(Box::pin(EBSGasTracker::new(x, y, z)));

            (*self.world).tracker_ids.insert((x, y, z), handle);

            let tracker = &mut *self.trackers.get_pointer_mut(handle).unwrap();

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

                                adj_tracker.neighbours.set(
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

    pub fn patch_ebs(
        &self,
        ebs: Handle,
        patches: &[VoxelPatch],
        mut gradients: Option<&mut GradientBuffer>,
    ) {
        if patches.len() == 1 {
            dbg!(&patches);
        }

        let world = unsafe { &mut *self.world };

        let tracker: *mut EBSGasTracker = match world.trackers.get_mut(ebs) {
            Some(t) => &mut **t,
            None => {
                panic!("Expected {ebs:?} to be valid EBS handle");
            }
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
                        tracker,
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

    pub fn tick_ebs(&mut self, ebs: Handle, mut gradients: Option<&mut GradientBuffer>) {
        let world = unsafe { &mut *self.world };

        let tracker: *mut EBSGasTracker = match world.trackers.get_pointer_mut(ebs) {
            Some(t) => t,
            None => {
                panic!("Expected {ebs:?} to be valid EBS handle");
            }
        };

        unsafe {
            for i in (*tracker).active_voxels.iter() {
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

                    // We don't want to check half of the adjacent voxels because they'll likely call .mix on the
                    // current voxel.
                    // The only case where we want to call .mix on these voxels is if they're WORLD_ATMOSPHERE voxels,
                    // because those voxels don't tick.
                    let skippable = match dir {
                        Direction::Down | Direction::South | Direction::West => true,
                        Direction::Up | Direction::North | Direction::East => false,
                    };

                    let (adj_tracker, adj_voxel) =
                        match get_relative(&mut self.trackers, tracker, x, y, z, dir) {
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

                    if skippable && !adj_voxel.get_is_atmosphere() {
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

                    if moved > 0.1
                        && let Some(gradients) = &mut gradients
                    {
                        gradients.add_gradient(x, y, z, dir, moved);
                    }
                }
            }
        }
    }
}
