use proc_macro2::TokenStream;
use quote::{ToTokens, format_ident};
use syn::*;

fn escape(s: &str) -> String {
    let mut out = String::new();

    let mut underscore_count = 0;

    for c in s.chars() {
        if c == '_' {
            underscore_count += 1;
            continue;
        }

        if underscore_count > 0 {
            out.push_str(&format!("_{underscore_count}"));
            underscore_count = 0;
        }

        if c == '.' {
            out.push('_');
        } else {
            out.push(c);
        }
    }

    out
}

pub fn jni_export(attr: TokenStream, item: TokenStream) -> TokenStream {
    let attr: LitStr = match syn::parse2(attr) {
        Ok(x) => x,
        Err(e) => {
            return e.to_compile_error();
        }
    };

    let mut item: ItemFn = match syn::parse2(item) {
        Ok(x) => x,
        Err(e) => {
            return e.to_compile_error();
        }
    };

    item.attrs.push(parse_quote! {
        #[unsafe(no_mangle)]
    });

    item.sig.abi = Some(parse_quote!(extern "system"));

    item.sig.ident = format_ident!(
        "Java_{}_{}",
        escape(&attr.value()),
        escape(&item.sig.ident.to_string())
    );

    item.into_token_stream()
}
