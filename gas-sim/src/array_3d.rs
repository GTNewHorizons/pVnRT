#[derive(Debug, Clone)]
pub struct Array3D<T, const N: usize>
where
    [T; N * N * N]: Sized,
{
    pub data: [T; N * N * N],
}

impl<T, const N: usize> Array3D<T, N>
where
    T: Default + Copy,
    [T; N * N * N]: Sized,
{
    pub fn new() -> Self {
        Self {
            data: [T::default(); _],
        }
    }
}

impl<T, const N: usize> Array3D<T, N>
where
    [T; N * N * N]: Sized,
{
    pub fn get(&self, x: usize, y: usize, z: usize) -> &T {
        if x >= N {
            panic!("Invalid X: {x} (should be within 0..{})", N);
        }
        if y >= N {
            panic!("Invalid Y: {y} (should be within 0..{})", N);
        }
        if z >= N {
            panic!("Invalid Z: {z} (should be within 0..{})", N);
        }

        &self.data[((z * N + y) * N + x)]
    }

    pub fn set(&mut self, x: usize, y: usize, z: usize, mut value: T) -> T {
        if x >= N {
            panic!("Invalid X: {x} (should be within 0..{})", N);
        }
        if y >= N {
            panic!("Invalid Y: {y} (should be within 0..{})", N);
        }
        if z >= N {
            panic!("Invalid Z: {z} (should be within 0..{})", N);
        }

        std::mem::swap(&mut self.data[(z * N + y) * N + x], &mut value);

        value
    }
}

#[derive(Debug, Clone)]
pub struct OffsetArray3D<T, const N: usize, const O: isize>
where
    [T; N * N * N]: Sized,
{
    pub data: [T; N * N * N],
}

impl<T, const N: usize, const O: isize> OffsetArray3D<T, N, O>
where
    T: Default + Copy,
    [T; N * N * N]: Sized,
{
    pub fn new() -> Self {
        Self {
            data: [T::default(); _],
        }
    }
}

impl<T, const N: usize, const O: isize> OffsetArray3D<T, N, O>
where
    [T; N * N * N]: Sized,
{
    pub fn get(&self, x: isize, y: isize, z: isize) -> &T {
        if x < O || x >= N as isize + O {
            panic!(
                "Invalid X: {x} (should be within {}..{})",
                O,
                N as isize - O
            );
        }
        if y < O || y >= N as isize + O {
            panic!(
                "Invalid Y: {y} (should be within {}..{})",
                O,
                N as isize - O
            );
        }
        if z < O || z >= N as isize + O {
            panic!(
                "Invalid Z: {z} (should be within {}..{})",
                O,
                N as isize - O
            );
        }

        let x = x - O;
        let y = y - O;
        let z = z - O;

        &self.data[((z * N as isize + y) * N as isize + x) as usize]
    }

    pub fn set(&mut self, x: isize, y: isize, z: isize, mut value: T) -> T {
        if x < O || x >= N as isize + O {
            panic!(
                "Invalid X: {x} (should be within {}..{})",
                O,
                N as isize - O
            );
        }
        if y < O || y >= N as isize + O {
            panic!(
                "Invalid Y: {y} (should be within {}..{})",
                O,
                N as isize - O
            );
        }
        if z < O || z >= N as isize + O {
            panic!(
                "Invalid Z: {z} (should be within {}..{})",
                O,
                N as isize - O
            );
        }

        let x = x - O;
        let y = y - O;
        let z = z - O;

        std::mem::swap(
            &mut self.data[((z * N as isize + y) * N as isize + x) as usize],
            &mut value,
        );

        value
    }
}
