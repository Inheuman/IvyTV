//! Gain stage with a peak limiter, plus L/R peak and momentary loudness (LUFS) metering.
//! Works in place on interleaved 16-bit PCM.

use std::sync::atomic::{AtomicU32, Ordering};

pub const METERS: usize = 7; // in L, in R, out L, out R (dBFS), LUFS, reduction dB, update count
const FLOOR_DB: f32 = -70.0;
const CEILING: f64 = 0.891_250_938; // -1 dBFS

#[derive(Clone, Copy, Default)]
struct Biquad {
    b: [f64; 3],
    a: [f64; 2],
}

impl Biquad {
    fn run(&self, z: &mut [f64; 2], x: f64) -> f64 {
        let y = self.b[0] * x + z[0];
        z[0] = self.b[1] * x - self.a[0] * y + z[1];
        z[1] = self.b[2] * x - self.a[1] * y;
        y
    }
}

/// The two K-weighting filters of ITU-R BS.1770, derived for any sample rate.
fn k_filters(rate: f64) -> [Biquad; 2] {
    let shelf = {
        let k = (std::f64::consts::PI * 1681.974450955533 / rate).tan();
        let q = 0.7071752369554196;
        let vh = 10f64.powf(3.999843853973347 / 20.0);
        let vb = vh.powf(0.4996667741545416);
        let a0 = 1.0 + k / q + k * k;
        Biquad {
            b: [(vh + vb * k / q + k * k) / a0, 2.0 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0],
            a: [2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0],
        }
    };
    let high_pass = {
        let k = (std::f64::consts::PI * 38.13547087602444 / rate).tan();
        let q = 0.5003270373238773;
        let a0 = 1.0 + k / q + k * k;
        Biquad { b: [1.0, -2.0, 1.0], a: [2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0] }
    };
    [shelf, high_pass]
}

pub struct Limiter {
    channels: usize,
    filters: [Biquad; 2],
    state: Vec<[[f64; 2]; 2]>,
    envelope: f64,
    release: f64,
    // Momentary loudness is the last four 100 ms blocks.
    block_len: usize,
    block_fill: usize,
    block_sum: f64,
    blocks: [f64; 4],
    next_block: usize,
    lufs: f32,
    updates: u32,
}

fn db(x: f64) -> f32 {
    if x <= 0.0 { FLOOR_DB } else { (20.0 * x.log10() as f32).max(FLOOR_DB) }
}

impl Limiter {
    pub fn new(rate: u32, channels: usize) -> Self {
        let rate = f64::from(rate.max(8_000));
        let channels = channels.clamp(1, 8);
        Limiter {
            channels,
            filters: k_filters(rate),
            state: vec![[[0.0; 2]; 2]; channels],
            envelope: 1.0,
            release: 1.0 - (-1.0 / (0.150 * rate)).exp(),
            block_len: (rate / 10.0) as usize,
            block_fill: 0,
            block_sum: 0.0,
            blocks: [0.0; 4],
            next_block: 0,
            lufs: FLOOR_DB,
            updates: 0,
        }
    }

    /// BS.1770 channel weights for Android's order (FL FR FC LFE BL BR …).
    fn weight(&self, c: usize) -> f64 {
        match (self.channels, c) {
            (6.., 3) => 0.0,
            (6.., 4..) => 1.41,
            _ => 1.0,
        }
    }

    /// With `enabled` false the audio is left untouched and only measured.
    pub fn process(&mut self, pcm: &mut [i16], enabled: bool, gain_db: f32, meters: &mut [f32; METERS]) {
        let gain = if enabled { 10f64.powf(f64::from(gain_db.clamp(0.0, 20.0)) / 20.0) } else { 1.0 };
        let mut input = [0.0f64; 2];
        let mut output = [0.0f64; 2];
        let mut lowest = 1.0f64;
        for frame in pcm.chunks_exact_mut(self.channels) {
            let mut peak = 0.0f64;
            for (c, s) in frame.iter().enumerate() {
                let x = f64::from(*s) / 32768.0;
                if c < 2 { input[c] = input[c].max(x.abs()); }
                peak = peak.max(x.abs() * gain);
            }
            if enabled {
                // Instant attack, smooth release. All channels share it, so the stereo image stays put.
                let needed = if peak > CEILING { CEILING / peak } else { 1.0 };
                if needed < self.envelope {
                    self.envelope = needed;
                } else {
                    self.envelope += (needed - self.envelope) * self.release;
                }
                lowest = lowest.min(self.envelope);
            } else {
                self.envelope = 1.0;
            }
            let apply = gain * self.envelope;
            for (c, s) in frame.iter_mut().enumerate() {
                if enabled {
                    *s = (f64::from(*s) * apply).round().clamp(-32768.0, 32767.0) as i16;
                }
                let y = f64::from(*s) / 32768.0;
                if c < 2 { output[c] = output[c].max(y.abs()); }
                let [first, second] = &mut self.state[c];
                let k = self.filters[1].run(second, self.filters[0].run(first, y));
                self.block_sum += self.weight(c) * k * k;
            }
            self.block_fill += 1;
            if self.block_fill >= self.block_len {
                self.blocks[self.next_block] = self.block_sum / self.block_len as f64;
                self.next_block = (self.next_block + 1) % 4;
                self.block_fill = 0;
                self.block_sum = 0.0;
                let mean = self.blocks.iter().sum::<f64>() / 4.0;
                self.lufs = if mean > 0.0 { ((-0.691 + 10.0 * mean.log10()) as f32).max(FLOOR_DB) } else { FLOOR_DB };
            }
        }
        if self.channels == 1 {
            input[1] = input[0];
            output[1] = output[0];
        }
        self.updates = (self.updates + 1) % 1_000_000;
        // The meter values are written first; the update counter that vouches for them is then
        // published through an atomic release store, so a reader that observes a new counter also
        // observes the values written before it. (Kotlin reads the meters twice and compares, to
        // skip copies the audio thread tore mid-way; see LimiterView.kt.)
        let values = [db(input[0]), db(input[1]), db(output[0]), db(output[1]), self.lufs, -db(lowest)];
        // SAFETY: `meters` is the direct ByteBuffer Kotlin passed in — plain memory the audio
        // thread alone writes and the UI thread only reads (the JNI entry in lib.rs has checked
        // its capacity and 4-byte alignment). Element 6 is written atomically, typed as u32 with
        // the same bit pattern the f32 would have, so getFloat on the Kotlin side decodes it.
        unsafe {
            std::ptr::copy_nonoverlapping(values.as_ptr(), meters.as_mut_ptr(), 6);
            let counter = meters.as_mut_ptr().add(6).cast::<AtomicU32>();
            (*counter).store((self.updates as f32).to_bits(), Ordering::Release);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sine(amp: f64, rate: u32, seconds: f64) -> Vec<i16> {
        (0..(f64::from(rate) * seconds) as usize)
            .flat_map(|i| {
                let v = (amp * 32767.0 * (std::f64::consts::TAU * 997.0 * i as f64 / f64::from(rate)).sin()) as i16;
                [v, v]
            })
            .collect()
    }

    #[test]
    fn never_passes_the_ceiling() {
        let mut pcm = sine(0.9, 48_000, 0.5);
        let mut m = [0.0; METERS];
        Limiter::new(48_000, 2).process(&mut pcm, true, 12.0, &mut m);
        assert!(pcm.iter().all(|&s| f64::from(s).abs() <= CEILING * 32768.0 + 1.0));
        assert!(m[5] > 9.0, "reduction {}", m[5]);
    }

    #[test]
    fn off_leaves_audio_alone_and_reads_reference_loudness() {
        // BS.1770: a 997 Hz sine at -23 dBFS in both channels reads -23 LUFS.
        let mut pcm = sine(10f64.powf(-23.0 / 20.0), 48_000, 1.0);
        let before = pcm.clone();
        let mut m = [0.0; METERS];
        Limiter::new(48_000, 2).process(&mut pcm, false, 12.0, &mut m);
        assert_eq!(pcm, before);
        assert!((m[4] + 23.0).abs() < 0.2, "LUFS {}", m[4]);
    }
}
