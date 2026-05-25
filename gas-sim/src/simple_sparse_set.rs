use std::fmt::Debug;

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
pub struct SimpleSparseSet<T> {
    pub free_indices: BitSet,
    pub data: Vec<T>,
}

impl<T> SimpleSparseSet<T> {
    pub fn new() -> Self {
        Self::with_capacity(0)
    }

    pub fn with_capacity(capacity: usize) -> Self {
        Self {
            free_indices: BitSet::new(),
            data: Vec::with_capacity(capacity),
        }
    }

    pub fn get(&self, index: usize) -> Option<&T> {
        self.data.get(index)
    }

    pub fn get_mut(&mut self, index: usize) -> Option<&mut T> {
        self.data.get_mut(index)
    }

    pub fn insert(&mut self, data: T) -> usize {
        if let Some(free) = self.free_indices.take() {
            self.data[free as usize] = data;

            free as usize
        } else {
            let index = self.data.len();

            self.data.push(data);

            index as usize
        }
    }

    pub fn replace(&mut self, index: usize, value: T) -> T {
        std::mem::replace(&mut self.data[index], value)
    }
}

impl<T: Default> SimpleSparseSet<T> {
    pub fn remove(&mut self, index: usize) -> T {
        self.replace(index, Default::default())
    }
}
