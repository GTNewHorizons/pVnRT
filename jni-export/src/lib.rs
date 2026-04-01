use proc_macro::TokenStream;

mod bit_struct;
mod jni_export;

#[proc_macro_attribute]
pub fn jni_export(attr: TokenStream, item: TokenStream) -> TokenStream {
    jni_export::jni_export(attr.into(), item.into()).into()
}

/// Defines a bit-packed struct backed by a single integer.
///
/// # Syntax
///
/// ```text
/// bit_struct! {
///     [attributes]
///     [visibility] struct Name: BackingType {
///         field_name: FieldType [start_bit..end_bit],
///         flag_name: bool [bit],
///         ...
///     }
/// }
/// ```
///
/// - `BackingType` must be an unsigned integer primitive (`u8`, `u16`, `u32`, `u64`).
/// - `[start_bit..end_bit]` is a half-open range (start inclusive, end exclusive).
/// - For single-bit fields, `[n]` is shorthand for `[n..n+1]`.
/// - `bool` fields use `[n]` and generate a presence-check getter.
/// - All other field types are extracted/inserted via `as` casts; use unsigned
///   integer types (`u8`, `u32`, `usize`, …) to avoid sign-extension surprises.
///
/// # Generated API
///
/// - `Name::new(value: BackingType) -> Name`
/// - `Name::raw(self) -> BackingType`
/// - `Name::get_<field>(self) -> FieldType` for each field
/// - `Name::set_<field>(&mut self, value: FieldType)` for each field
///
/// # Example
///
/// ```rust
/// use jni_export::bit_struct;
///
/// bit_struct! {
///     #[derive(Debug)]
///     pub struct Voxel: u32 {
///         /// 2-bit status code stored at bits 12–13.
///         status: u32 [12..14],
///         /// 12-bit pointer into the gas buffer (bits 0–11).
///         gas_pointer: usize [0..12],
///         /// Presence flag for the gas pointer (bit 14).
///         has_gas: bool [14],
///         /// 6-bit occlusion mask (bits 20–25).
///         occlusion: u8 [20..26],
///         /// 4-bit quantised volume (bits 15–18).
///         volume: u32 [15..19],
///     }
/// }
/// ```
#[proc_macro]
pub fn bit_struct(input: TokenStream) -> TokenStream {
    bit_struct::bit_struct(input.into()).into()
}

