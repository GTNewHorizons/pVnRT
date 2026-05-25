use proc_macro2::TokenStream;
use quote::{format_ident, quote};
use syn::{
    Attribute, Ident, LitInt, Token, Type, Visibility, braced, bracketed,
    parse::{Parse, ParseStream, Result},
};

struct BitStructDef {
    attrs: Vec<Attribute>,
    vis: Visibility,
    name: Ident,
    backing_type: Ident,
    fields: Vec<BitField>,
}

struct BitField {
    attrs: Vec<Attribute>,
    name: Ident,
    ty: Type,
    /// Inclusive start bit.
    start: u32,
    /// Exclusive end bit.
    end: u32,
}

impl Parse for BitStructDef {
    fn parse(input: ParseStream) -> Result<Self> {
        let attrs = input.call(Attribute::parse_outer)?;
        let vis: Visibility = input.parse()?;
        let _struct_kw: Token![struct] = input.parse()?;
        let name: Ident = input.parse()?;
        let _colon: Token![:] = input.parse()?;
        let backing_type: Ident = input.parse()?;

        let content;
        braced!(content in input);

        let mut fields = Vec::new();

        while !content.is_empty() {
            let attrs = content.call(Attribute::parse_outer)?;
            let name: Ident = content.parse()?;
            let _colon: Token![:] = content.parse()?;
            let ty: Type = content.parse()?;

            let range_content;
            bracketed!(range_content in content);

            let start: LitInt = range_content.parse()?;
            let start: u32 = start.base10_parse()?;

            let end = if range_content.peek(Token![..]) {
                let _: Token![..] = range_content.parse()?;
                let end: LitInt = range_content.parse()?;
                end.base10_parse::<u32>()?
            } else {
                // Single-bit field: [n] is shorthand for [n..n+1]
                start + 1
            };

            if end <= start {
                return Err(syn::Error::new_spanned(
                    &name,
                    format!("bit range end ({end}) must be greater than start ({start})"),
                ));
            }

            fields.push(BitField {
                attrs,
                name,
                ty,
                start,
                end,
            });

            // Allow trailing comma
            if content.peek(Token![,]) {
                let _: Token![,] = content.parse()?;
            }
        }

        Ok(Self {
            attrs,
            vis,
            name,
            backing_type,
            fields,
        })
    }
}

fn is_bool_type(ty: &Type) -> bool {
    matches!(ty, Type::Path(p) if p.path.is_ident("bool"))
}

pub fn bit_struct(input: TokenStream) -> TokenStream {
    let def: BitStructDef = match syn::parse2(input) {
        Ok(x) => x,
        Err(e) => return e.to_compile_error(),
    };

    let attrs = &def.attrs;
    let vis = &def.vis;
    let name = &def.name;
    let backing = &def.backing_type;

    let mut methods = vec![];

    for field in &def.fields {
        let field_name = &field.name;
        let field_ty = &field.ty;
        let start = field.start;
        let bits = field.end - field.start;
        let field_attrs = &field.attrs;

        let getter = format_ident!("get_{}", field_name);
        let setter = format_ident!("set_{}", field_name);

        let doc1 = format!(
            "Start: {start}. End: {}. Bits: {}. Range: 0..={}",
            field.end,
            bits,
            (0b1 << bits) - 1
        );

        if is_bool_type(field_ty) {
            methods.push(quote! {
                #(#field_attrs)*
                #[inline]
                #[doc = #doc1]
                pub const fn #getter(self) -> bool {
                    (self.0 >> #start) & 1 != 0
                }

                #(#field_attrs)*
                #[inline]
                #[doc = #doc1]
                pub const fn #setter(&mut self, value: bool) {
                    if value {
                        self.0 = self.0 | (1 << #start);
                    } else {
                        self.0 = self.0 & !(1 << #start);
                    }
                }
            });
        } else {
            // Compute the mask as a u64 literal; cast to the backing type in generated code.
            let mask: u64 = if bits >= 64 {
                u64::MAX
            } else {
                (1u64 << bits) - 1
            };

            methods.push(quote! {
                #(#field_attrs)*
                #[inline]
                #[doc = #doc1]
                pub const fn #getter(self) -> #field_ty {
                    ((self.0 >> #start) & (#mask as #backing)) as #field_ty
                }

                #(#field_attrs)*
                #[inline]
                #[doc = #doc1]
                pub const fn #setter(&mut self, value: #field_ty) {
                    self.0 = self.0 & !(((#mask as #backing)) << #start)
                        | (((value as #backing) & (#mask as #backing)) << #start);
                }
            });
        }
    }

    let debug_fields: Vec<_> = def
        .fields
        .iter()
        .map(|field| {
            let field_name = &field.name;
            let getter = format_ident!("get_{}", field_name);
            let name_str = field_name.to_string();
            quote! {
                .field(#name_str, &self.#getter())
            }
        })
        .collect();

    let name_str = name.to_string();

    let init_args: Vec<_> = def
        .fields
        .iter()
        .map(|field| {
            let field_ty = &field.ty;
            let field_name = &field.name;
            quote! {
                #field_name: #field_ty
            }
        })
        .collect();

    let init: Vec<_> = def
        .fields
        .iter()
        .map(|field| {
            let field_name = &field.name;
            let setter = format_ident!("set_{}", field_name);
            quote! {
                value.#setter(#field_name);
            }
        })
        .collect();

    quote! {
        #(#attrs)*
        #[derive(Clone, Copy, Default)]
        #[repr(transparent)]
        #vis struct #name(#backing);

        impl #name {
            pub const fn new(#(#init_args),*) -> Self {
                let mut value: Self = unsafe {MaybeUninit::zeroed().assume_init()};
                #(#init)*
                value
            }

            #[inline]
            pub const fn wrap(value: #backing) -> Self {
                Self(value)
            }

            #[inline]
            pub const fn raw(self) -> #backing {
                self.0
            }

            pub const fn to_le_bytes(self) -> [u8; size_of::<#backing>()] {
                self.raw().to_le_bytes()
            }

            pub const fn to_be_bytes(self) -> [u8; size_of::<#backing>()] {
                self.raw().to_be_bytes()
            }

            pub const fn to_ne_bytes(self) -> [u8; size_of::<#backing>()] {
                self.raw().to_ne_bytes()
            }

            pub const fn from_le_bytes(data: [u8; size_of::<#backing>()]) -> Self {
                Self(<#backing>::from_le_bytes(data))
            }

            pub const fn from_be_bytes(data: [u8; size_of::<#backing>()]) -> Self {
                Self(<#backing>::from_be_bytes(data))
            }

            pub const fn from_ne_bytes(data: [u8; size_of::<#backing>()]) -> Self {
                Self(<#backing>::from_ne_bytes(data))
            }

            #(#methods)*
        }

        impl ::std::convert::From<#backing> for #name {
            fn from(value: #backing) -> Self {
                Self(value)
            }
        }

        impl ::std::convert::From<#name> for #backing {
            fn from(value: #name) -> Self {
                value.0
            }
        }

        impl ::std::ops::Deref for #name {
            type Target = #backing;

            fn deref(&self) -> &Self::Target {
                &self.0
            }
        }

        impl ::std::fmt::Debug for #name {
            fn fmt(&self, f: &mut ::std::fmt::Formatter<'_>) -> ::std::fmt::Result {
                f.debug_struct(#name_str)
                    #(#debug_fields)*
                    .finish()
            }
        }
    }
}
