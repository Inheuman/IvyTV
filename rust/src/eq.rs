//! The 31-band equalizer. Works in place on interleaved 16-bit PCM.

/// Centre frequencies in Hz; must match EQ_FREQS in Equalizer.kt.
const FREQS: [u32; 31] = [
    20, 25, 32, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800, 1000, 1250, 1600,
    2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000, 20000,
];
pub const BANDS: usize = FREQS.len();
const Q: f64 = 2.0;
/// Above this level (about -0.9 dBFS) peaks are rounded off instead of clipped.
const KNEE: f64 = 29491.0;
const HEADROOM: f64 = 3277.0;

pub struct Equalizer {
    rate: f64,
    channels: usize,
    flat: bool,
    coef: [[f64; 5]; BANDS],
    active: [bool; BANDS],
    state: Vec<[f64; 2]>, // per band, then per channel
}

fn soften(x: f64) -> f64 {
    let a = x.abs();
    if a <= KNEE {
        return x;
    }
    (KNEE + HEADROOM * ((a - KNEE) / HEADROOM).tanh()).copysign(x)
}

impl Equalizer {
    pub fn new(rate: u32, channels: usize) -> Self {
        let channels = channels.clamp(1, 8);
        Equalizer {
            rate: f64::from(rate),
            channels,
            flat: true,
            coef: [[0.0; 5]; BANDS],
            active: [false; BANDS],
            state: vec![[0.0; 2]; BANDS * channels],
        }
    }

    pub fn set_gains(&mut self, gains: &[f32; BANDS]) {
        self.flat = gains.iter().all(|&g| g == 0.0);
        if self.flat {
            return;
        }
        let limit = self.rate * 0.47;
        for (i, (&db, &freq)) in gains.iter().zip(FREQS.iter()).enumerate() {
            let f0 = f64::from(freq);
            let on = db != 0.0 && f0 < limit;
            if on && !self.active[i] {
                self.state[i * self.channels..(i + 1) * self.channels].fill([0.0; 2]);
            }
            self.active[i] = on;
            if !on {
                continue;
            }
            let a = 10f64.powf(f64::from(db) / 40.0);
            let w0 = 2.0 * std::f64::consts::PI * f0 / self.rate;
            let alpha = w0.sin() / (2.0 * Q);
            let cw = w0.cos();
            let a0 = 1.0 + alpha / a;
            self.coef[i] = [
                (1.0 + alpha * a) / a0,
                (-2.0 * cw) / a0,
                (1.0 - alpha * a) / a0,
                (-2.0 * cw) / a0,
                (1.0 - alpha / a) / a0,
            ];
        }
    }

    /// With every band at 0 dB the audio is not touched at all.
    pub fn process(&mut self, pcm: &mut [i16]) {
        if self.flat {
            return;
        }
        for frame in pcm.chunks_exact_mut(self.channels) {
            for (c, sample) in frame.iter_mut().enumerate() {
                let mut x = f64::from(*sample);
                for (b, k) in self.coef.iter().enumerate() {
                    if !self.active[b] {
                        continue;
                    }
                    let z = &mut self.state[b * self.channels + c];
                    let y = k[0] * x + z[0];
                    z[0] = k[1] * x - k[3] * y + z[1];
                    z[1] = k[2] * x - k[4] * y;
                    x = y;
                }
                // Rounds halves upwards, like Kotlin's roundToInt.
                *sample = (soften(x) + 0.5).floor().clamp(-32768.0, 32767.0) as i16;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn flat_changes_nothing_and_boost_is_louder() {
        let original: Vec<i16> =
            (0..48_000).map(|i| (8000.0 * (std::f64::consts::TAU * 1000.0 * i as f64 / 48_000.0).sin()) as i16).collect();
        let mut pcm = original.clone();
        let mut eq = Equalizer::new(48_000, 1);
        eq.set_gains(&[0.0; BANDS]);
        eq.process(&mut pcm);
        assert_eq!(pcm, original);

        let mut gains = [0.0; BANDS];
        gains[17] = 6.0; // 1 kHz
        eq.set_gains(&gains);
        eq.process(&mut pcm);
        let peak = pcm[24_000..].iter().map(|s| s.unsigned_abs()).max().unwrap();
        assert!((15_800..16_200).contains(&peak), "peak {peak}");
    }
}
