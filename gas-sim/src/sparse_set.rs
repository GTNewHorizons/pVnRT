use std::{
    fmt::Debug,
    marker::PhantomData,
    ops::Deref,
    pin::Pin,
    ptr::{null, null_mut},
};

#[derive(Clone, Copy, PartialEq, Eq, Default)]
#[repr(transparent)]
pub struct Handle(u64);

const fn mask(n: u64) -> u64 {
    (1 << n) - 1
}

impl Handle {
    pub fn new(id: u64, generation: u16) -> Self {
        Handle(((id & mask(48)) << 16) | (generation as u64 & mask(16)))
    }

    pub fn raw(self) -> u64 {
        self.0
    }

    pub fn from_raw(raw: u64) -> Self {
        Self(raw)
    }

    pub fn id(&self) -> u64 {
        (self.0 & mask(48)) >> 16
    }

    pub fn generation(&self) -> u16 {
        (self.0 & mask(16)) as u16
    }
}

impl Debug for Handle {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("Handle")
            .field("id", &self.id())
            .field("generation", &self.generation())
            .finish()
    }
}

#[derive(Debug, PartialEq, Eq)]
pub struct TypedHandle<T> {
    pub handle: Handle,
    pub _t: PhantomData<T>,
}

impl<T> TypedHandle<T> {
    pub fn new(handle: Handle) -> Self {
        TypedHandle {
            handle,
            _t: Default::default(),
        }
    }

    pub fn to_handle(&self) -> Handle {
        self.handle
    }
}

impl<T> From<Handle> for TypedHandle<T> {
    fn from(value: Handle) -> Self {
        TypedHandle {
            handle: value,
            _t: Default::default(),
        }
    }
}

impl<T> From<TypedHandle<T>> for Handle {
    fn from(value: TypedHandle<T>) -> Self {
        value.handle
    }
}

impl<T> Deref for TypedHandle<T> {
    type Target = Handle;

    fn deref(&self) -> &Self::Target {
        &self.handle
    }
}

impl<T> Clone for TypedHandle<T> {
    fn clone(&self) -> Self {
        Self {
            handle: self.handle.clone(),
            _t: self._t.clone(),
        }
    }
}

impl<T> Copy for TypedHandle<T> {}

impl<T> Default for TypedHandle<T> {
    fn default() -> Self {
        Self {
            handle: Default::default(),
            _t: Default::default(),
        }
    }
}

#[derive(Debug, Clone)]
pub struct BitSet {
    storage: Vec<u32>,
}

impl BitSet {
    pub fn new() -> Self {
        Self {
            storage: Vec::new(),
        }
    }

    pub fn set(&mut self, index: u64) {
        let page = (index / 32) as usize;

        if self.storage.len() <= page {
            self.storage.resize(page + 1, 0);
        }

        self.storage[page] |= 1 << (index % 32);
    }

    pub fn take(&mut self) -> Option<u64> {
        for i in (0..self.storage.len()).rev() {
            let value = self.storage[i];

            if let Some(highest) = value.highest_one() {
                return Some((i * 32) as u64 + highest as u64);
            } else {
                self.storage.remove(i);
            }
        }

        None
    }
}

#[derive(Debug, Clone)]
pub struct SparseSet<T> {
    pub free_indices: BitSet,
    pub data: Vec<Option<(u16, T)>>,
    pub generation: u16,
}

impl<T> SparseSet<T> {
    pub fn new() -> Self {
        Self::with_capacity(0)
    }

    pub fn with_capacity(capacity: usize) -> Self {
        Self {
            free_indices: BitSet::new(),
            data: Vec::with_capacity(capacity),
            generation: 0,
        }
    }

    pub fn get(&self, handle: Handle) -> Option<&T> {
        let index = handle.id() as usize;

        let (g, value) = self.data.get(index).map(Option::as_ref).flatten()?;

        if *g != handle.generation() {
            None
        } else {
            Some(value)
        }
    }

    pub fn get_mut(&mut self, handle: Handle) -> Option<&mut T> {
        let index = handle.id() as usize;

        let (g, value) = self.data.get_mut(index).map(Option::as_mut).flatten()?;

        if *g != handle.generation() {
            None
        } else {
            Some(value)
        }
    }

    pub fn insert(&mut self, data: T) -> Handle {
        let g = self.generation;
        self.generation += 1;

        if let Some(free) = self.free_indices.take() {
            self.data[free as usize] = Some((g, data));

            Handle::new(free, g)
        } else {
            let index = self.data.len();

            self.data.push(Some((g, data)));

            Handle::new(index as u64, g)
        }
    }

    pub fn remove(&mut self, handle: Handle) -> Option<T> {
        let index = handle.id() as usize;

        let (g, _) = self.data.get(index).map(Option::as_ref).flatten()?;

        if *g != handle.generation() {
            None
        } else {
            let (_, value) = std::mem::replace(&mut self.data[index], None).unwrap();

            Some(value)
        }
    }

    pub fn iter(&self) -> impl Iterator<Item = (Handle, &T)> {
        self.data
            .iter()
            .enumerate()
            .filter(|(_, o)| o.is_some())
            .map(|(i, o)| {
                let (g, value) = o.as_ref().unwrap();

                (Handle::new(i as u64, *g), value)
            })
    }

    pub fn is_empty(&self) -> bool {
        self.data.iter().all(Option::is_none)
    }
}

impl<T> SparseSet<Pin<Box<T>>> {
    pub fn get_pointer(&self, handle: Handle) -> Option<*const T> {
        Some(&**self.get(handle)?)
    }

    pub fn get_pointer_mut(&mut self, handle: Handle) -> Option<*mut T> {
        Some(self.get_pointer(handle)?.cast_mut())
    }
}
