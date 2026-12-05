use proc_macro::TokenStream;
use quote::quote;
use syn::{
    parse_macro_input, DeriveInput, Lit, Meta,
    Expr,
};
use syn::parse::Parser;

fn parse_string(expr: &Expr) -> Option<String> {
    if let Expr::Lit(e) = expr {
        if let Lit::Str(s) = &e.lit {
            return Some(s.value());
        }
    }
    None
}

fn parse_string_list(expr: &Expr) -> Vec<String> {
    if let Expr::Array(arr) = expr {
        return arr.elems.iter().filter_map(parse_string).collect();
    }
    // Single string literal treated as one-element list
    if let Some(s) = parse_string(expr) {
        return vec![s];
    }
    Vec::new()
}

fn parse_plugin_attr(attr: TokenStream) -> (String, String, String, Vec<String>, Vec<String>, Vec<String>, Vec<String>, Vec<String>, Option<String>) {
    let mut plugin_name = String::new();
    let mut plugin_namespace = String::new();
    let mut plugin_version = String::new();
    let mut capabilities: Vec<String> = Vec::new();
    let mut published_events: Vec<String> = Vec::new();
    let mut subscribed_events: Vec<String> = Vec::new();
    let mut dependencies: Vec<String> = Vec::new();
    let mut contracts: Vec<String> = Vec::new();
    let mut i18n_dir: Option<String> = None;

    let parser = syn::punctuated::Punctuated::<Meta, syn::Token![,]>::parse_terminated;
    let args: syn::punctuated::Punctuated<Meta, syn::Token![,]> =
        parser.parse(attr.into()).unwrap_or_default();

    for meta in &args {
        if let Meta::NameValue(nv) = meta {
            let key = nv.path.get_ident().map(|i| i.to_string()).unwrap_or_default();
            match key.as_str() {
                "name" => plugin_name = parse_string(&nv.value).unwrap_or_default(),
                "namespace" => plugin_namespace = parse_string(&nv.value).unwrap_or_default(),
                "version" => plugin_version = parse_string(&nv.value).unwrap_or_default(),
                "capabilities" => capabilities = parse_string_list(&nv.value),
                "published_events" => published_events = parse_string_list(&nv.value),
                "subscribed_events" => subscribed_events = parse_string_list(&nv.value),
                "dependencies" => dependencies = parse_string_list(&nv.value),
                "contracts" => contracts = parse_string_list(&nv.value),
                "i18n_dir" => i18n_dir = parse_string(&nv.value),
                _ => {}
            }
        }
    }

    (plugin_name, plugin_namespace, plugin_version, capabilities, published_events, subscribed_events, dependencies, contracts, i18n_dir)
}

fn load_i18n_section_json(i18n_dir: &str) -> Result<String, String> {
    let manifest_dir = std::env::var("CARGO_MANIFEST_DIR")
        .map_err(|e| format!("CARGO_MANIFEST_DIR not set: {e}"))?;
    let dir_path = std::path::Path::new(&manifest_dir).join(i18n_dir);
    let read_dir = std::fs::read_dir(&dir_path)
        .map_err(|e| format!("Failed to read i18n_dir '{}': {e}", dir_path.display()))?;

    let mut entries: Vec<(String, String)> = Vec::new();
    for entry in read_dir {
        let entry = entry.map_err(|e| format!("Failed to read i18n entry: {e}"))?;
        let path = entry.path();
        if path.extension().and_then(|s| s.to_str()) == Some("json") {
            let stem = path
                .file_stem()
                .and_then(|s| s.to_str())
                .ok_or_else(|| format!("Invalid i18n filename: {}", path.display()))?
                .to_string();
            let raw = std::fs::read_to_string(&path)
                .map_err(|e| format!("Failed to read '{}': {e}", path.display()))?;
            entries.push((stem, raw.trim().to_string()));
        }
    }
    entries.sort_by(|a, b| a.0.cmp(&b.0));

    let body: Vec<String> = entries
        .into_iter()
        .map(|(locale, json)| format!(r#""{}":{}"#, locale, json))
        .collect();
    Ok(format!("{{{}}}", body.join(",")))
}

fn escape_json_str(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for c in s.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out
}

/// Format a list of strings as a JSON array: `["a","b","c"]`
fn serde_json_fmt(items: &[String]) -> String {
    let inner: Vec<String> = items
        .iter()
        .map(|s| format!("\"{}\"", escape_json_str(s)))
        .collect();
    format!("[{}]", inner.join(","))
}

/// Attribute macro that generates all Wasm FFI boilerplate for a plugin struct.
///
/// The struct must implement `Default` and `twonote_wasm_sdk::Plugin`.
///
/// # Example
/// ```rust,ignore
/// use twonote_wasm_sdk::prelude::*;
///
/// #[plugin(name = "Counter", namespace = "org.twonote.counter", version = "0.1.0")]
/// #[derive(Default)]
/// struct CounterPlugin { count: i32 }
///
/// impl Plugin for CounterPlugin {
///     fn init(&mut self, ctx: &Context) { ... }
/// }
/// ```
#[proc_macro_attribute]
pub fn plugin(attr: TokenStream, item: TokenStream) -> TokenStream {
    let input = parse_macro_input!(item as DeriveInput);
    let name = &input.ident;

    let (plugin_name, plugin_namespace, plugin_version, capabilities, published_events, subscribed_events, dependencies, contracts, i18n_dir) = parse_plugin_attr(attr);

    if plugin_name.is_empty() || plugin_namespace.is_empty() || plugin_version.is_empty() {
        return syn::Error::new(
            name.span(),
            "plugin attribute requires `name`, `namespace`, and `version` fields"
        ).to_compile_error().into();
    }

    let caps_json = if capabilities.is_empty() {
        String::new()
    } else {
        format!(r#","capabilities":{}"#, serde_json_fmt(&capabilities))
    };
    let pub_events_json = if published_events.is_empty() {
        String::new()
    } else {
        format!(r#","publishedEvents":{}"#, serde_json_fmt(&published_events))
    };
    let sub_events_json = if subscribed_events.is_empty() {
        String::new()
    } else {
        format!(r#","subscribedEvents":{}"#, serde_json_fmt(&subscribed_events))
    };
    let deps_json = if dependencies.is_empty() {
        String::new()
    } else {
        format!(r#","dependencies":{}"#, serde_json_fmt(&dependencies))
    };
    let contracts_json = if contracts.is_empty() {
        String::new()
    } else {
        format!(r#","contracts":{}"#, serde_json_fmt(&contracts))
    };
    let extra = format!("{}{}{}{}{}", caps_json, pub_events_json, sub_events_json, deps_json, contracts_json);

    let metadata_json = format!(
        r#"{{"name":"{}","namespace":"{}","version":"{}"{}}}"#,
        escape_json_str(&plugin_name),
        escape_json_str(&plugin_namespace),
        escape_json_str(&plugin_version),
        extra
    );
    let metadata_bytes = metadata_json.as_bytes();
    let metadata_len = metadata_bytes.len();

    let i18n_static = if let Some(dir) = i18n_dir {
        match load_i18n_section_json(&dir) {
            Ok(i18n_json) => {
                let i18n_bytes = i18n_json.as_bytes();
                let i18n_len = i18n_bytes.len();
                quote! {
                    #[used]
                    #[link_section = "plugin_i18n"]
                    static _PLUGIN_I18N: [u8; #i18n_len] = [#(#i18n_bytes),*];
                }
            }
            Err(err) => {
                return syn::Error::new(name.span(), err).to_compile_error().into();
            }
        }
    } else {
        quote! {}
    };

    let expanded = quote! {
        #input

        #[used]
        #[link_section = "plugin_metadata"]
        static _PLUGIN_META: [u8; #metadata_len] = [#(#metadata_bytes),*];

        #i18n_static

        #[no_mangle]
        pub extern "C" fn plugin_load() -> i32 {
            let mut plugin = <#name as std::default::Default>::default();
            let ctx = twonote_wasm_sdk::Context;
            twonote_wasm_sdk::Plugin::init(&mut plugin, &ctx);
            twonote_wasm_sdk::plugin_store::set(Box::new(plugin));
            0
        }

        #[no_mangle]
        pub extern "C" fn plugin_unload() -> i32 {
            twonote_wasm_sdk::plugin_store::take();
            0
        }

        #[no_mangle]
        pub extern "C" fn plugin_suspend() -> i32 {
            twonote_wasm_sdk::plugin_store::with_mut(|p| p.suspend());
            0
        }

        #[no_mangle]
        pub extern "C" fn plugin_resume() -> i32 {
            twonote_wasm_sdk::plugin_store::with_mut(|p| p.resume());
            0
        }
    };

    expanded.into()
}
