pub mod dash_flac;
pub mod dsp;
pub mod safe_net;

use jni::objects::{JByteArray, JClass, JFloatArray, JString};
use jni::sys::{jbyteArray, jdouble, jdoubleArray, jfloatArray, jint};
use jni::JNIEnv;
use reqwest::blocking::Client;
use reqwest::header::{HeaderMap, HeaderName, HeaderValue, RANGE};
use std::collections::BTreeMap;
use std::sync::OnceLock;
use std::time::Duration;

fn response_bytes(status: u16, bytes: Vec<u8>, start: u64, end: u64) -> Result<Vec<u8>, String> {
    let count = end.checked_sub(start).and_then(|n| n.checked_add(1))
        .and_then(|n| usize::try_from(n).ok()).ok_or("invalid audio range")?;
    match status {
        206 if bytes.len() == count => Ok(bytes),
        206 => Err(format!("short CDN range: expected {count}, received {}", bytes.len())),
        200 => {
            let from = usize::try_from(start).map_err(|_| "range overflow")?;
            let to = from.checked_add(count).ok_or("range overflow")?;
            bytes.get(from..to).map(|s| s.to_vec()).ok_or("truncated full CDN response".into())
        }
        _ => Err(format!("CDN HTTP {status}")),
    }
}

static CLIENT: OnceLock<Result<Client, String>> = OnceLock::new();

fn fetch(url: &str, headers: &str, start: u64, end: u64) -> Result<Vec<u8>, String> {
    let client = CLIENT.get_or_init(|| Client::builder()
        .connect_timeout(Duration::from_secs(3))
        .timeout(Duration::from_secs(6))
        .pool_idle_timeout(Duration::from_secs(15))
        .tcp_nodelay(true)
        .redirect(reqwest::redirect::Policy::custom(|attempt| {
            if attempt.url().scheme() != "https" {
                attempt.error("audio CDN redirect must use HTTPS")
            } else if attempt.previous().len() >= 10 {
                attempt.error("too many audio CDN redirects")
            } else {
                attempt.follow()
            }
        }))
        .build().map_err(|e| e.to_string())).as_ref().map_err(Clone::clone)?;
    let parsed = reqwest::Url::parse(url).map_err(|e| e.to_string())?;
    if parsed.scheme() != "https" { return Err("audio CDN must use HTTPS".into()); }
    let fields: BTreeMap<String, String> = serde_json::from_str(headers).map_err(|e| e.to_string())?;
    let mut h = HeaderMap::new();
    for (name, value) in fields {
        h.insert(HeaderName::from_bytes(name.as_bytes()).map_err(|e| e.to_string())?, HeaderValue::from_str(&value).map_err(|e| e.to_string())?);
    }
    h.insert(RANGE, HeaderValue::from_str(&format!("bytes={start}-{end}")).map_err(|e| e.to_string())?);
    let response = client.get(parsed).headers(h).send().map_err(|e| format!("CDN transport: {}", e.without_url()))?;
    let status = response.status().as_u16();
    let bytes = response.bytes().map_err(|e| e.without_url().to_string())?.to_vec();
    response_bytes(status, bytes, start, end)
}

#[no_mangle]
pub extern "system" fn Java_app_myspoti_engine_android_RustAudioTransport_fetchNative(
    mut env: JNIEnv, _class: JClass, url: JString, headers: JString, start: i64, end: i64,
) -> jbyteArray {
    let result = (|| -> Result<_, String> {
        if start < 0 || end < start { return Err("invalid audio range".into()); }
        let url: String = env.get_string(&url).map_err(|e| e.to_string())?.into();
        let headers: String = env.get_string(&headers).map_err(|e| e.to_string())?.into();
        fetch(&url, &headers, start as u64, end as u64)
    })();
    match result {
        Ok(bytes) => match env.byte_array_from_slice(&bytes) {
            Ok(array) => array.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        Err(error) => {
            let _ = env.throw_new("java/io/IOException", error);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_music_spotui_video_AudioAlign_featuresNative(
    env: JNIEnv,
    _class: JClass,
    samples: JFloatArray,
) -> jdoubleArray {
    let len = match env.get_array_length(&samples) {
        Ok(n) if n >= 0 => n as usize,
        _ => return std::ptr::null_mut(),
    };
    let mut pcm = vec![0.0f32; len];
    if env.get_float_array_region(&samples, 0, &mut pcm).is_err() {
        return std::ptr::null_mut();
    }
    let flat = dsp::audio_align_features(&pcm);
    let out = match env.new_double_array(flat.len() as i32) {
        Ok(a) => a,
        Err(_) => return std::ptr::null_mut(),
    };
    if !flat.is_empty() && env.set_double_array_region(&out, 0, &flat).is_err() {
        return std::ptr::null_mut();
    }
    out.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_app_myspoti_automix_RustDsp_onsetFeaturesNative(
    env: JNIEnv,
    _class: JClass,
    mid: JFloatArray,
    length: jint,
    bass_low_hz: jdouble,
    bass_high_hz: jdouble,
) -> jfloatArray {
    let arr_len = match env.get_array_length(&mid) {
        Ok(n) if n >= 0 => n as usize,
        _ => return std::ptr::null_mut(),
    };
    let effective = (length.max(0) as usize).min(arr_len);
    let mut pcm = vec![0.0f32; effective];
    if effective > 0 && env.get_float_array_region(&mid, 0, &mut pcm).is_err() {
        return std::ptr::null_mut();
    }
    let packed = dsp::automix_onset_features(&pcm, effective, bass_low_hz, bass_high_hz);
    let out = match env.new_float_array(packed.len() as i32) {
        Ok(a) => a,
        Err(_) => return std::ptr::null_mut(),
    };
    if !packed.is_empty() && env.set_float_array_region(&out, 0, &packed).is_err() {
        return std::ptr::null_mut();
    }
    out.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_music_spotui_data_offline_DashFlacRemux_extractStreamInfoNative(
    env: JNIEnv,
    _class: JClass,
    init: JByteArray,
) -> jbyteArray {
    let bytes = match env.convert_byte_array(init) {
        Ok(b) => b,
        Err(_) => return std::ptr::null_mut(),
    };
    match dash_flac::extract_stream_info(&bytes) {
        Some(info) => match env.byte_array_from_slice(&info) {
            Ok(a) => a.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_music_spotui_data_offline_DashFlacRemux_extractMdatNative(
    env: JNIEnv,
    _class: JClass,
    seg: JByteArray,
) -> jbyteArray {
    let bytes = match env.convert_byte_array(seg) {
        Ok(b) => b,
        Err(_) => return std::ptr::null_mut(),
    };
    let payload = dash_flac::extract_mdat_payloads(&bytes);
    match env.byte_array_from_slice(&payload) {
        Ok(a) => a.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_app_myspoti_extensions_SafeNet_isPrivateAddressNative(
    env: JNIEnv,
    _class: JClass,
    addr: JByteArray,
) -> jint {
    let bytes = match env.convert_byte_array(addr) {
        Ok(b) => b,
        Err(_) => return -1,
    };
    match safe_net::is_private_address(&bytes) {
        Some(true) => 1,
        Some(false) => 0,
        None => -1,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn connection_failure_does_not_disclose_a_signed_url() {
        let result = fetch("https://127.0.0.1:0/audio?signature=test-private-cdn-signature", "{}", 0, 1);
        let error = result.unwrap_err();
        assert!(!error.contains("test-private-cdn-signature"), "transport leaked a signed URL");
    }

    #[test]
    fn partial_content_must_have_the_requested_length() {
        assert_eq!(response_bytes(206, vec![1,2,3], 10, 12).unwrap(), vec![1,2,3]);
        assert!(response_bytes(206, vec![1,2], 10, 12).is_err());
    }
    #[test]
    fn full_response_is_sliced_by_absolute_range() {
        assert_eq!(response_bytes(200, vec![0,1,2,3,4], 2, 3).unwrap(), vec![2,3]);
        assert!(response_bytes(200, vec![0,1], 2, 3).is_err());
    }
    #[test]
    fn rejects_server_errors_and_invalid_ranges() {
        assert!(response_bytes(503, vec![], 0, 1).is_err());
        assert!(response_bytes(206, vec![], 9, 8).is_err());
    }
}
