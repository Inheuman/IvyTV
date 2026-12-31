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
/// The passthrough biquad. A band with no gain carries these coefficients, and a band whose
/// slider returns to 0 dB glides back onto them before it stops running.
const IDENTITY: [f64; 5] = [1.0, 0.0, 0.0, 0.0, 0.0];
/// Coefficients glide toward their targets with this time constant, so a slider move re-tunes
/// the live filter continuously instead of stepping it sample-exact (which clicks).
const GLIDE_TAU: f64 = 0.03;
/// A coefficient this close to its target has arrived and stops gliding.
const ARRIVED: f64 = 1e-9;

pub struct Equalizer {
    rate: f64,
    channels: usize,
    coef: [[f64; 5]; BANDS],   // what the filters run with now, gliding toward target
    target: [[f64; 5]; BANDS], // what the last set_gains asked for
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
            coef: [IDENTITY; BANDS],
            target: [IDENTITY; BANDS],
            active: [false; BANDS],
            state: vec![[0.0; 2]; BANDS * channels],
        }
    }

    pub fn set_gains(&mut self, gains: &[f32; BANDS]) {
        let limit = self.rate * 0.47;
        for (i, (&db, &freq)) in gains.iter().zip(FREQS.iter()).enumerate() {
            let f0 = f64::from(freq);
            let on = db != 0.0 && f0 < limit;
            if on && !self.active[i] {
                self.state[i * self.channels..(i + 1) * self.channels].fill([0.0; 2]);
            }
            self.active[i] = on;
            self.target[i] = if on {
                let a = 10f64.powf(f64::from(db) / 40.0);
                let w0 = 2.0 * std::f64::consts::PI * f0 / self.rate;
                let alpha = w0.sin() / (2.0 * Q);
                let cw = w0.cos();
                let a0 = 1.0 + alpha / a;
                [
                    (1.0 + alpha * a) / a0,
                    (-2.0 * cw) / a0,
                    (1.0 - alpha * a) / a0,
                    (-2.0 * cw) / a0,
                    (1.0 - alpha / a) / a0,
                ]
            } else {
                IDENTITY
            };
        }
    }

    /// Every coefficient is a linear blend of two stable filters' coefficients, and the
    /// stability region of a biquad is convex, so the whole glide stays stable.
    pub fn process(&mut self, pcm: &mut [i16]) {
        // Bands that already match their target either run as they are or are exactly
        // passthrough (skipped); the rest glide toward their target while the audio runs.
        let mut skip = [false; BANDS];
        let mut moving = [false; BANDS];
        let mut any = false;
        for b in 0..BANDS {
            moving[b] = self.coef[b] != self.target[b];
            skip[b] = !moving[b] && self.coef[b] == IDENTITY;
            any |= !skip[b];
        }
        if !any {
            return; // every band is exactly passthrough: the audio is not touched at all
        }
        let g = 1.0 - (-1.0 / (self.rate * GLIDE_TAU)).exp();
        for frame in pcm.chunks_exact_mut(self.channels) {
            for (c, sample) in frame.iter_mut().enumerate() {
                let mut x = f64::from(*sample);
                for b in 0..BANDS {
                    if skip[b] {
                        continue;
                    }
                    if moving[b] {
                        let (k, t) = (&mut self.coef[b], &self.target[b]);
                        for j in 0..5 {
                            k[j] += (t[j] - k[j]) * g;
                        }
                    }
                    let k = &self.coef[b];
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
        // A band that has come close enough to its target snaps onto it, so the comparisons
        // above switch the equalizer back to its untouched fast path once everything settled.
        for b in 0..BANDS {
            if moving[b]
                && self.coef[b].iter().zip(self.target[b].iter()).all(|(k, t)| (t - k).abs() <= ARRIVED)
            {
                self.coef[b] = self.target[b];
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

    #[test]
    fn set_gains_only_moves_the_target_and_process_glides_there() {
        let mut eq = Equalizer::new(48_000, 1);
        let mut gains = [0.0; BANDS];
        gains[17] = 6.0;
        eq.set_gains(&gains);
        // Nothing has stepped yet: the coefficients move while audio is being processed.
        assert_eq!(eq.coef[17], IDENTITY);
        let mut one = [100i16];
        eq.process(&mut one);
        assert!(eq.coef[17][0] > IDENTITY[0], "gliding up, not jumping");
        assert!(eq.coef[17][0] < eq.target[17][0], "not there after one sample");
    }

    #[test]
    fn switching_off_fades_out_then_leaves_the_audio_alone() {
        let original: Vec<i16> =
            (0..96_000).map(|i| (8000.0 * (std::f64::consts::TAU * 1000.0 * i as f64 / 48_000.0).sin()) as i16).collect();
        let mut eq = Equalizer::new(48_000, 1);
        let mut gains = [0.0; BANDS];
        gains[17] = 9.0;
        eq.set_gains(&gains);
        eq.process(&mut original.clone());
        // Back to flat: the band fades out over the buffer instead of dropping out in one step.
        let mut fading = original.clone();
        eq.set_gains(&[0.0; BANDS]);
        eq.process(&mut fading);
        assert_ne!(fading, original, "the band is still audible while it fades");
        // Once settled, flat means untouched again, bit for bit.
        let mut warm = original.clone();
        for _ in 0..3 {
            eq.process(&mut warm);
        }
        let mut tail = original.clone();
        eq.process(&mut tail);
        assert_eq!(tail, original);
    }
}
