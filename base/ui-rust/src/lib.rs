use std::borrow::Cow;
use std::sync::OnceLock;

use serde_json::Value;

const PARITY_INVENTORY_JSON: &str = include_str!("../../../docs/rust-ui-parity.json");
const STACK_KEY_CAP: usize = 128;

static PARITY_INVENTORY: OnceLock<Value> = OnceLock::new();

#[inline]
fn join_profile_key(base: &str, profile: &str) -> String {
    let mut key = String::with_capacity(base.len() + 1 + profile.len());
    key.push_str(base);
    key.push('@');
    key.push_str(profile);
    key
}

pub fn profile_key(base: &str, profile: Option<&str>, default_profile: &str) -> String {
    match profile {
        Some(profile) if profile != default_profile => join_profile_key(base, profile),
        _ => base.to_owned(),
    }
}

pub fn profile_key_cow<'a>(
    base: &'a str,
    profile: Option<&str>,
    default_profile: &str,
) -> Cow<'a, str> {
    match profile {
        Some(profile) if profile != default_profile => Cow::Owned(join_profile_key(base, profile)),
        _ => Cow::Borrowed(base),
    }
}

pub fn preference<'a>(
    values: &'a Value,
    base: &str,
    profile: Option<&str>,
    default_profile: &str,
) -> Option<&'a Value> {
    let map = values.as_object()?;
    if map.is_empty() {
        return None;
    }

    match profile {
        Some(profile) if profile != default_profile => {
            if base.len() < STACK_KEY_CAP && profile.len() <= STACK_KEY_CAP - 1 - base.len() {
                let mut buf = [0u8; STACK_KEY_CAP];
                let base_len = base.len();
                let total_len = base_len + 1 + profile.len();
                buf[..base_len].copy_from_slice(base.as_bytes());
                buf[base_len] = b'@';
                buf[base_len + 1..total_len].copy_from_slice(profile.as_bytes());
                if let Ok(key) = std::str::from_utf8(&buf[..total_len]) {
                    return map.get(key).or_else(|| map.get(base));
                }
            }
            let key = join_profile_key(base, profile);
            map.get(key.as_str()).or_else(|| map.get(base))
        }
        _ => map.get(base),
    }
}

pub fn parity_inventory_ref() -> Result<&'static Value, serde_json::Error> {
    if let Some(cached) = PARITY_INVENTORY.get() {
        return Ok(cached);
    }
    let parsed: Value = serde_json::from_str(PARITY_INVENTORY_JSON)?;
    let _ = PARITY_INVENTORY.set(parsed);
    Ok(PARITY_INVENTORY.get().expect("parity inventory initialized"))
}

pub fn parity_inventory() -> Result<Value, serde_json::Error> {
    parity_inventory_ref().map(Clone::clone)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn default_account_keeps_existing_keys() {
        assert_eq!(profile_key("public_music", Some("default"), "default"), "public_music");
        assert!(matches!(
            profile_key_cow("public_music", Some("default"), "default"),
            Cow::Borrowed("public_music")
        ));
        assert!(matches!(
            profile_key_cow("public_music", None, "default"),
            Cow::Borrowed("public_music")
        ));
        assert!(matches!(
            profile_key_cow("public_music", Some("second"), "default"),
            Cow::Owned(ref s) if s == "public_music@second"
        ));
    }

    #[test]
    fn additional_account_inherits_until_overridden() {
        let values = json!({"public_music": true, "public_music@second": false});
        assert_eq!(preference(&values, "public_music", Some("default"), "default"), Some(&json!(true)));
        assert_eq!(preference(&values, "public_music", None, "default"), Some(&json!(true)));
        assert_eq!(preference(&values, "public_music", Some("second"), "default"), Some(&json!(false)));
        assert_eq!(preference(&values, "public_music", Some("third"), "default"), Some(&json!(true)));
        assert_eq!(preference(&Value::Null, "public_music", Some("second"), "default"), None);
    }

    #[test]
    fn long_profile_key_falls_back_to_heap() {
        let base = "a".repeat(100);
        let profile = "b".repeat(40);
        let scoped = format!("{base}@{profile}");
        let mut map = serde_json::Map::new();
        map.insert(base.clone(), json!(1));
        map.insert(scoped, json!(2));
        let values = Value::Object(map);

        assert_eq!(preference(&values, &base, Some(&profile), "default"), Some(&json!(2)));
        assert_eq!(preference(&values, &base, Some("other"), "default"), Some(&json!(1)));
    }

    #[test]
    fn captured_inventory_retains_both_looks_and_preferences() {
        let inventory_ref_a = parity_inventory_ref().unwrap();
        let inventory_ref_b = parity_inventory_ref().unwrap();
        assert!(std::ptr::eq(inventory_ref_a, inventory_ref_b));

        let inventory = parity_inventory().unwrap();
        let ui = inventory["ui_files"].as_array().unwrap();
        assert!(ui.iter().any(|entry| entry["path"].as_str().unwrap().contains("immersive/")));
        assert!(ui.iter().any(|entry| entry["path"].as_str().unwrap().ends_with("screens/SettingsScreen.kt")));
        assert_eq!(inventory["preferences"].as_array().unwrap().len(), 15);
    }
}
