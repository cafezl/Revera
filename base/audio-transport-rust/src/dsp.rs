use std::f64::consts::PI;
use std::sync::OnceLock;

const N1024: usize = 1024;
const M512: usize = N1024 / 2;

/// Precomputed 512-pt complex FFT + real-to-complex unpack tables for 1024-pt real STFT frames.
struct Rfft1024Plan {
    bitrev: Vec<(u16, u16)>,
    tw_re: [f64; M512],
    tw_im: [f64; M512],
    unpack_re: [f64; M512 / 2],
    unpack_im: [f64; M512 / 2],
}

impl Rfft1024Plan {
    fn get() -> &'static Self {
        static PLAN: OnceLock<Rfft1024Plan> = OnceLock::new();
        PLAN.get_or_init(|| {
            let mut bitrev = Vec::with_capacity(M512 / 2);
            let mut j = 0usize;
            for i in 1..M512 {
                let mut bit = M512 >> 1;
                while (j & bit) != 0 {
                    j ^= bit;
                    bit >>= 1;
                }
                j ^= bit;
                if i < j {
                    bitrev.push((i as u16, j as u16));
                }
            }

            let mut tw_re = [0.0f64; M512];
            let mut tw_im = [0.0f64; M512];
            let mut len = 2usize;
            while len <= M512 {
                let half = len >> 1;
                let step = -2.0 * PI / (len as f64);
                for k in 0..half {
                    let ang = step * (k as f64);
                    tw_re[half + k] = ang.cos();
                    tw_im[half + k] = ang.sin();
                }
                len <<= 1;
            }

            let mut unpack_re = [0.0f64; M512 / 2];
            let mut unpack_im = [0.0f64; M512 / 2];
            let unpack_step = -2.0 * PI / (N1024 as f64);
            for k in 0..M512 / 2 {
                let ang = unpack_step * (k as f64);
                unpack_re[k] = ang.cos();
                unpack_im[k] = ang.sin();
            }

            Rfft1024Plan {
                bitrev,
                tw_re,
                tw_im,
                unpack_re,
                unpack_im,
            }
        })
    }

    /// Computes the 513-bin power spectrum `|X[k]|^2` (`k = 0..=512`) of a 1024-pt real signal
    /// packed as even samples in `re[0..512]` and odd samples in `im[0..512]`.
    #[inline]
    fn rfft_power(&self, re: &mut [f64; M512], im: &mut [f64; M512], power: &mut [f64; M512 + 1]) {
        for &(i, j) in &self.bitrev {
            let (i, j) = (i as usize, j as usize);
            re.swap(i, j);
            im.swap(i, j);
        }

        // Stage 1 (len = 2, half = 1): twiddle is (1, 0), no multiplications needed.
        let mut i = 0usize;
        while i < M512 {
            let a_re = re[i];
            let b_re = re[i + 1];
            re[i] = a_re + b_re;
            re[i + 1] = a_re - b_re;
            let a_im = im[i];
            let b_im = im[i + 1];
            im[i] = a_im + b_im;
            im[i + 1] = a_im - b_im;
            i += 2;
        }

        let mut len = 4usize;
        while len <= M512 {
            let half = len >> 1;
            let tw_re = &self.tw_re[half..len];
            let tw_im = &self.tw_im[half..len];
            let mut i = 0usize;
            while i < M512 {
                for k in 0..half {
                    let a = i + k;
                    let b = a + half;
                    let cr = tw_re[k];
                    let ci = tw_im[k];
                    let br = re[b];
                    let bi = im[b];
                    let xr = br * cr - bi * ci;
                    let xi = br * ci + bi * cr;
                    re[b] = re[a] - xr;
                    im[b] = im[a] - xi;
                    re[a] += xr;
                    im[a] += xi;
                }
                i += len;
            }
            len <<= 1;
        }

        let dc = re[0] + im[0];
        let nyq = re[0] - im[0];
        power[0] = dc * dc;
        power[M512] = nyq * nyq;

        let quarter = M512 / 2;
        power[quarter] = re[quarter] * re[quarter] + im[quarter] * im[quarter];

        for k in 1..quarter {
            let m = M512 - k;
            let rk = re[k];
            let ik = im[k];
            let rm = re[m];
            let im_m = im[m];

            let e_re = 0.5 * (rk + rm);
            let e_im = 0.5 * (ik - im_m);
            let o_re = 0.5 * (ik + im_m);
            let o_im = 0.5 * (rm - rk);

            let wr = self.unpack_re[k];
            let wi = self.unpack_im[k];
            let t_re = o_re * wr - o_im * wi;
            let t_im = o_re * wi + o_im * wr;

            let xk_re = e_re + t_re;
            let xk_im = e_im + t_im;
            power[k] = xk_re * xk_re + xk_im * xk_im;

            let xm_re = e_re - t_re;
            let xm_im = t_im - e_im;
            power[m] = xm_re * xm_re + xm_im * xm_im;
        }
    }
}

struct AlignTables {
    win: [f64; N1024],
    band_ranges: [(usize, usize); 32],
}

impl AlignTables {
    fn get() -> &'static Self {
        static TABLES: OnceLock<AlignTables> = OnceLock::new();
        TABLES.get_or_init(|| {
            const SR: f64 = 11_025.0;
            const BANDS: usize = 32;

            let mut win = [0.0f64; N1024];
            for (i, w) in win.iter_mut().enumerate() {
                *w = 0.5 - 0.5 * (2.0 * PI * (i as f64) / ((N1024 - 1) as f64)).cos();
            }

            let mut edges = [0.0f64; BANDS + 1];
            let ratio = 5000.0f64 / 80.0;
            for (i, e) in edges.iter_mut().enumerate() {
                *e = 80.0 * ratio.powf((i as f64) / (BANDS as f64));
            }

            let mut band_ranges = [(0usize, 0usize); BANDS];
            let mut seen = [false; BANDS];
            for b in 0..=M512 {
                let f = (b as f64) * SR / (N1024 as f64);
                for i in 0..BANDS {
                    if f >= edges[i] && f < edges[i + 1] {
                        if !seen[i] {
                            band_ranges[i].0 = b;
                            seen[i] = true;
                        }
                        band_ranges[i].1 = b + 1;
                        break;
                    }
                }
            }

            AlignTables { win, band_ranges }
        })
    }
}

struct AutomixTables {
    win: [f64; N1024],
    edges: [usize; 41],
    bass_bands: usize,
    low_bin: usize,
    high_bin: usize,
}

impl AutomixTables {
    fn get() -> &'static Self {
        static TABLES: OnceLock<AutomixTables> = OnceLock::new();
        TABLES.get_or_init(|| {
            const RATE: f64 = 22_050.0;
            const BANDS: usize = 40;
            const LOW_HZ: f64 = 180.0;
            const HIGH_HZ: f64 = 2500.0;
            let bin_hz = RATE / (N1024 as f64);

            let mut win = [0.0f64; N1024];
            for (i, w) in win.iter_mut().enumerate() {
                *w = 0.5 * (1.0 - (2.0 * PI * (i as f64) / ((N1024 - 1) as f64)).cos());
            }

            let mut edges = [0usize; BANDS + 1];
            let log_ratio = 10_000.0f64 / 30.0;
            for (i, edge) in edges.iter_mut().enumerate() {
                let hz = 30.0 * log_ratio.powf((i as f64) / (BANDS as f64));
                *edge = ((hz / bin_hz).round() as usize).clamp(1, M512);
            }
            for i in 1..=BANDS {
                if edges[i] <= edges[i - 1] {
                    edges[i] = (edges[i - 1] + 1).min(M512);
                }
            }

            let bass_bands = (0..BANDS)
                .filter(|&b| (edges[b + 1] as f64) * bin_hz <= 150.0)
                .count()
                .max(2);
            let low_bin = (LOW_HZ / bin_hz) as usize;
            let high_bin = (HIGH_HZ / bin_hz) as usize;

            AutomixTables {
                win,
                edges,
                bass_bands,
                low_bin,
                high_bin,
            }
        })
    }
}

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
    const HOP: usize = 220;
    const N: usize = N1024;
    const BANDS: usize = 32;

    if samples.len() < N {
        return Vec::new();
    }
    let nf = 1 + (samples.len() - N) / HOP;
    let plan = Rfft1024Plan::get();
    let tables = AlignTables::get();
    let win = &tables.win;
    let band_ranges = &tables.band_ranges;

    let mut out = vec![0.0f64; nf * BANDS];
    let mut re = [0.0f64; M512];
    let mut im = [0.0f64; M512];
    let mut power = [0.0f64; M512 + 1];
    let mut prev = [0.0f64; BANDS];
    let mut sum = [0.0f64; BANDS];

    for (fr, row) in out.chunks_exact_mut(BANDS).enumerate() {
        let off = fr * HOP;
        let frame = &samples[off..off + N];
        for k in 0..M512 {
            let i = k * 2;
            re[k] = (frame[i] as f64) * win[i];
            im[k] = (frame[i + 1] as f64) * win[i + 1];
        }
        plan.rfft_power(&mut re, &mut im, &mut power);
        for k in 0..BANDS {
            let (start, end) = band_ranges[k];
            let mut e = 0.0;
            for &p in &power[start..end] {
                e += p;
            }
            let v = (1.0 + e * 1e3).ln();
            let diff = if fr == 0 { 0.0 } else { v - prev[k] };
            row[k] = diff;
            sum[k] += diff;
            prev[k] = v;
        }
    }

    let denom = nf.max(1) as f64;
    let inv_denom = 1.0 / denom;
    let mut mean = [0.0f64; BANDS];
    for k in 0..BANDS {
        mean[k] = sum[k] * inv_denom;
    }

    let mut var = [0.0f64; BANDS];
    for row in out.chunks_exact(BANDS) {
        for k in 0..BANDS {
            let d = row[k] - mean[k];
            var[k] += d * d;
        }
    }

    let mut inv_std = [0.0f64; BANDS];
    for k in 0..BANDS {
        inv_std[k] = 1.0 / ((var[k] * inv_denom).sqrt() + 1e-6);
    }

    for row in out.chunks_exact_mut(BANDS) {
        for k in 0..BANDS {
            row[k] = (row[k] - mean[k]) * inv_std[k];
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
    const N: usize = N1024;
    const BANDS: usize = 40;
    const POWER_NORM: f64 = (N * N) as f64 / 32.0;
    const INV_POWER_NORM: f64 = 1.0 / POWER_NORM;
    const BAND_SCALE: f64 = 1000.0 / ((N as f64) / 4.0);

    let effective_len = length.min(mid.len());
    let frames = if effective_len >= N {
        (effective_len - N) / HOP + 1
    } else {
        1
    };
    let bin_hz = RATE / (N as f64);

    let plan = Rfft1024Plan::get();
    let tables = AutomixTables::get();
    let win = &tables.win;
    let edges = &tables.edges;
    let bass_bands = tables.bass_bands;
    let low_bin = tables.low_bin;
    let high_bin = tables.high_bin;

    let bass_from = ((bass_low_hz / bin_hz).ceil() as usize).max(1);
    let bass_to = ((bass_high_hz / bin_hz).floor() as usize).min(M512);

    let mut out = vec![0.0f32; frames * 7];
    let (onset_out, rest) = out.split_at_mut(frames);
    let (bass_onset_out, rest) = rest.split_at_mut(frames);
    let (low_db_out, rest) = rest.split_at_mut(frames);
    let (mid_db_out, rest) = rest.split_at_mut(frames);
    let (high_db_out, rest) = rest.split_at_mut(frames);
    let (rms_db_out, bass_db_out) = rest.split_at_mut(frames);

    let mut re = [0.0f64; M512];
    let mut im = [0.0f64; M512];
    let mut power = [0.0f64; M512 + 1];
    let mut prev = [0.0f64; BANDS];
    let mut cur = [0.0f64; BANDS];

    for f in 0..frames {
        let start = f * HOP;
        if start + N <= effective_len {
            let frame = &mid[start..start + N];
            for k in 0..M512 {
                let i = k * 2;
                re[k] = (frame[i] as f64) * win[i];
                im[k] = (frame[i + 1] as f64) * win[i + 1];
            }
        } else {
            for k in 0..M512 {
                let i = k * 2;
                let s0 = if start + i < effective_len {
                    mid[start + i] as f64
                } else {
                    0.0
                };
                let s1 = if start + i + 1 < effective_len {
                    mid[start + i + 1] as f64
                } else {
                    0.0
                };
                re[k] = s0 * win[i];
                im[k] = s1 * win[i + 1];
            }
        }

        plan.rfft_power(&mut re, &mut im, &mut power);

        let mut low = 0.0;
        for &p in &power[1..low_bin] {
            low += p;
        }
        let mut mi = 0.0;
        for &p in &power[low_bin..high_bin] {
            mi += p;
        }
        let mut hi = 0.0;
        for &p in &power[high_bin..=M512] {
            hi += p;
        }
        let mut ba = 0.0;
        if bass_from <= bass_to {
            for &p in &power[bass_from..=bass_to] {
                ba += p;
            }
        }

        low_db_out[f] = db(low * INV_POWER_NORM);
        mid_db_out[f] = db(mi * INV_POWER_NORM);
        high_db_out[f] = db(hi * INV_POWER_NORM);
        rms_db_out[f] = db((low + mi + hi) * INV_POWER_NORM);
        bass_db_out[f] = db(ba * INV_POWER_NORM);

        for b in 0..BANDS {
            let mut s = 0.0;
            for &p in &power[edges[b]..edges[b + 1]] {
                s += p.sqrt();
            }
            cur[b] = (1.0 + s * BAND_SCALE).ln();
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
            onset_out[f] = all as f32;
            bass_onset_out[f] = bass as f32;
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
    fn rfft1024_power_matches_full_complex_fft() {
        let mut full_re = [0.0f64; N1024];
        let mut full_im = [0.0f64; N1024];
        let mut half_re = [0.0f64; M512];
        let mut half_im = [0.0f64; M512];
        for i in 0..N1024 {
            let v = (2.0 * PI * 37.0 * (i as f64) / (N1024 as f64)).sin()
                + 0.4 * (2.0 * PI * 193.0 * (i as f64) / (N1024 as f64)).cos()
                + 0.1 * ((i as f64) / (N1024 as f64));
            full_re[i] = v;
            if i % 2 == 0 {
                half_re[i / 2] = v;
            } else {
                half_im[i / 2] = v;
            }
        }
        fft_inplace(&mut full_re, &mut full_im, false);
        let mut rfft_pow = [0.0f64; M512 + 1];
        Rfft1024Plan::get().rfft_power(&mut half_re, &mut half_im, &mut rfft_pow);
        for k in 0..=M512 {
            let expected = full_re[k] * full_re[k] + full_im[k] * full_im[k];
            assert!((rfft_pow[k] - expected).abs() < 1e-9 * (1.0 + expected));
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
