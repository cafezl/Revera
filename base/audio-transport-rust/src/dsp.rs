use std::f64::consts::PI;

/// In-place radix-2 Cooley-Tukey FFT. `re.len()` must equal `im.len()` and be a power of two.
pub fn fft_inplace(re: &mut [f64], im: &mut [f64], inverse: bool) {
    let n = re.len();
    if n <= 1 || n != im.len() || !n.is_power_of_two() {
        return;
    }

    let mut j = 0usize;
    for i in 1..n {
        let mut bit = n >> 1;
        while (j & bit) != 0 {
            j ^= bit;
            bit >>= 1;
        }
        j ^= bit;
        if i < j {
            re.swap(i, j);
            im.swap(i, j);
        }
    }

    let sign = if inverse { 1.0 } else { -1.0 };
    let mut len = 2usize;
    while len <= n {
        let half = len >> 1;
        let ang = 2.0 * PI / (len as f64) * sign;
        let wr = ang.cos();
        let wi = ang.sin();
        let mut i = 0usize;
        while i < n {
            let mut cr = 1.0;
            let mut ci = 0.0;
            for k in 0..half {
                let a = i + k;
                let b = a + half;
                let xr = re[b] * cr - im[b] * ci;
                let xi = re[b] * ci + im[b] * cr;
                re[b] = re[a] - xr;
                im[b] = im[a] - xi;
                re[a] += xr;
                im[a] += xi;
                let nr = cr * wr - ci * wi;
                ci = cr * wi + ci * wr;
                cr = nr;
            }
            i += len;
        }
        len <<= 1;
    }

    if inverse {
        let inv_n = 1.0 / (n as f64);
        for k in 0..n {
            re[k] *= inv_n;
            im[k] *= inv_n;
        }
    }
}

/// Exact port of `AudioAlign.features(x: FloatArray)`:
/// 1024-pt Hann STFT at 11025 Hz, 220-sample hop, 32 log-spaced bands (80 Hz–5 kHz),
/// spectral flux, z-scored per band. Returns a flat `nf * 32` vector.
pub fn audio_align_features(samples: &[f32]) -> Vec<f64> {
    const SR: f64 = 11_025.0;
    const HOP: usize = 220;
    const N: usize = 1024;
    const BANDS: usize = 32;

    if samples.len() < N {
        return Vec::new();
    }
    let nf = 1 + (samples.len() - N) / HOP;

    let mut win = [0.0f64; N];
    for (i, w) in win.iter_mut().enumerate() {
        *w = 0.5 - 0.5 * (2.0 * PI * (i as f64) / ((N - 1) as f64)).cos();
    }

    let mut edges = [0.0f64; BANDS + 1];
    let ratio = 5000.0f64 / 80.0;
    for (i, e) in edges.iter_mut().enumerate() {
        *e = 80.0 * ratio.powf((i as f64) / (BANDS as f64));
    }

    let mut bin_of = [-1i8; N / 2 + 1];
    for (b, slot) in bin_of.iter_mut().enumerate() {
        let f = (b as f64) * SR / (N as f64);
        for i in 0..BANDS {
            if f >= edges[i] && f < edges[i + 1] {
                *slot = i as i8;
                break;
            }
        }
    }

    let mut out = vec![0.0f64; nf * BANDS];
    let mut re = [0.0f64; N];
    let mut im = [0.0f64; N];
    let mut prev = [0.0f64; BANDS];

    for fr in 0..nf {
        let off = fr * HOP;
        for i in 0..N {
            re[i] = (samples[off + i] as f64) * win[i];
            im[i] = 0.0;
        }
        fft_inplace(&mut re, &mut im, false);
        let mut e = [0.0f64; BANDS];
        for b in 0..=N / 2 {
            let band = bin_of[b];
            if band >= 0 {
                e[band as usize] += re[b] * re[b] + im[b] * im[b];
            }
        }
        let row = &mut out[fr * BANDS..(fr + 1) * BANDS];
        for k in 0..BANDS {
            let v = (1.0 + e[k] * 1e3).ln();
            row[k] = if fr == 0 { 0.0 } else { v - prev[k] };
            prev[k] = v;
        }
    }

    let denom = nf.max(1) as f64;
    for k in 0..BANDS {
        let mut m = 0.0;
        for fr in 0..nf {
            m += out[fr * BANDS + k];
        }
        m /= denom;
        let mut s = 0.0;
        for fr in 0..nf {
            let d = out[fr * BANDS + k] - m;
            s += d * d;
        }
        s = (s / denom).sqrt() + 1e-6;
        for fr in 0..nf {
            let idx = fr * BANDS + k;
            out[idx] = (out[idx] - m) / s;
        }
    }

    out
}

#[inline]
fn db(power: f64) -> f32 {
    (10.0 * (power + 1e-12).log10()).max(-120.0) as f32
}

/// Exact port of `app.myspoti.automix.Features` onset + band dB pass.
/// Returns packed `[onset[frames], bassOnset[frames], lowDb[frames], midDb[frames], highDb[frames], rmsDb[frames], bassDb[frames]]`.
pub fn automix_onset_features(mid: &[f32], length: usize, bass_low_hz: f64, bass_high_hz: f64) -> Vec<f32> {
    const RATE: f64 = 22_050.0;
    const HOP: usize = 256;
    const N: usize = 1024;
    const BANDS: usize = 40;
    const LOW_HZ: f64 = 180.0;
    const HIGH_HZ: f64 = 2500.0;
    const POWER_NORM: f64 = (N * N) as f64 / 32.0;

    let effective_len = length.min(mid.len());
    let frames = if effective_len >= N {
        (effective_len - N) / HOP + 1
    } else {
        1
    };
    let bin_hz = RATE / (N as f64);

    let mut win = [0.0f64; N];
    for (i, w) in win.iter_mut().enumerate() {
        *w = 0.5 * (1.0 - (2.0 * PI * (i as f64) / ((N - 1) as f64)).cos());
    }

    let mut edges = [0usize; BANDS + 1];
    let log_ratio = 10_000.0f64 / 30.0;
    for (i, edge) in edges.iter_mut().enumerate() {
        let hz = 30.0 * log_ratio.powf((i as f64) / (BANDS as f64));
        *edge = ((hz / bin_hz).round() as usize).clamp(1, N / 2);
    }
    for i in 1..=BANDS {
        if edges[i] <= edges[i - 1] {
            edges[i] = (edges[i - 1] + 1).min(N / 2);
        }
    }

    let bass_bands = (0..BANDS)
        .filter(|&b| (edges[b + 1] as f64) * bin_hz <= 150.0)
        .count()
        .max(2);
    let low_bin = (LOW_HZ / bin_hz) as usize;
    let high_bin = (HIGH_HZ / bin_hz) as usize;
    let bass_from = ((bass_low_hz / bin_hz).ceil() as usize).max(1);
    let bass_to = (bass_high_hz / bin_hz).floor() as usize;

    let mut out = vec![0.0f32; frames * 7];
    let mut re = [0.0f64; N];
    let mut im = [0.0f64; N];
    let mut mag = [0.0f64; N / 2 + 1];
    let mut prev = [0.0f64; BANDS];
    let mut cur = [0.0f64; BANDS];

    for f in 0..frames {
        let start = f * HOP;
        for i in 0..N {
            let s = if start + i < effective_len {
                mid[start + i] as f64
            } else {
                0.0
            };
            re[i] = s * win[i];
            im[i] = 0.0;
        }
        fft_inplace(&mut re, &mut im, false);
        for k in 0..=N / 2 {
            mag[k] = (re[k] * re[k] + im[k] * im[k]).sqrt();
        }

        let mut low = 0.0;
        let mut mi = 0.0;
        let mut hi = 0.0;
        let mut ba = 0.0;
        for k in 1..=N / 2 {
            let p = mag[k] * mag[k];
            if k < low_bin {
                low += p;
            } else if k < high_bin {
                mi += p;
            } else {
                hi += p;
            }
            if k >= bass_from && k <= bass_to {
                ba += p;
            }
        }

        out[2 * frames + f] = db(low / POWER_NORM);
        out[3 * frames + f] = db(mi / POWER_NORM);
        out[4 * frames + f] = db(hi / POWER_NORM);
        out[5 * frames + f] = db((low + mi + hi) / POWER_NORM);
        out[6 * frames + f] = db(ba / POWER_NORM);

        for b in 0..BANDS {
            let mut s = 0.0;
            for k in edges[b]..edges[b + 1] {
                s += mag[k];
            }
            cur[b] = (1.0 + 1000.0 * s / ((N as f64) / 4.0)).ln();
        }

        if f > 0 {
            let mut all = 0.0;
            let mut bass = 0.0;
            for b in 0..BANDS {
                let d = cur[b] - prev[b];
                if d > 0.0 {
                    all += d;
                    if b < bass_bands {
                        bass += d;
                    }
                }
            }
            out[f] = all as f32;
            out[frames + f] = bass as f32;
        }
        std::mem::swap(&mut prev, &mut cur);
    }

    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fft_round_trip_recovers_signal() {
        let orig = [1.0, -0.5, 0.25, 0.75, -1.0, 0.0, 0.5, -0.25];
        let mut re = orig;
        let mut im = [0.0; 8];
        fft_inplace(&mut re, &mut im, false);
        fft_inplace(&mut re, &mut im, true);
        for (a, b) in orig.iter().zip(re.iter()) {
            assert!((a - b).abs() < 1e-12);
        }
    }

    #[test]
    fn audio_align_features_produces_finite_zscored_bands() {
        let pcm: Vec<f32> = (0..4096)
            .map(|i| (2.0 * PI * 440.0 * (i as f64) / 11_025.0).sin() as f32)
            .collect();
        let feat = audio_align_features(&pcm);
        let expected_frames = 1 + (4096 - 1024) / 220;
        assert_eq!(feat.len(), expected_frames * 32);
        assert!(feat.iter().all(|v| v.is_finite()));
    }

    #[test]
    fn automix_onset_features_matches_expected_layout() {
        let pcm: Vec<f32> = (0..4096)
            .map(|i| (2.0 * PI * 100.0 * (i as f64) / 22_050.0).sin() as f32)
            .collect();
        let out = automix_onset_features(&pcm, pcm.len(), 35.0, 140.0);
        let frames = (4096 - 1024) / 256 + 1;
        assert_eq!(out.len(), frames * 7);
        assert!(out.iter().all(|v| v.is_finite()));
    }
}
