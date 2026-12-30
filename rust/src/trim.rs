//! The logo margin-trim scan: the artwork bounds inside one bitmap, found in its pixel bytes, so
//! Kotlin can crop the bitmap without ever holding a per-logo pixel array on the Java heap.

/// Scans the RGBA bytes of one ARGB_8888 bitmap (`4 × width × height` bytes, the layout
/// `Bitmap.copyPixelsToBuffer` produces) and returns `left, top, right, bottom, clear`.
///
/// The background is the top-left pixel, and it counts as plain when it is transparent, near-white
/// or near-black; the trim only happens when the other three corners agree with it. `clear` is 1
/// when that background is transparent. `left` is -1 when there is nothing to trim.
pub fn scan(pixels: &[u8], width: usize, height: usize) -> [i32; 5] {
    let (w, h) = (width.max(1), height.max(1));
    if pixels.len() < w * h * 4 {
        return [-1, -1, -1, -1, 0];
    }
    let at = |i: usize| (pixels[i * 4], pixels[i * 4 + 1], pixels[i * 4 + 2], pixels[i * 4 + 3]);
    let (bg_r, bg_g, bg_b, bg_a) = at(0);
    let clear = bg_a < 16;
    let plain = clear || bg_r.min(bg_g).min(bg_b) > 235 || bg_r.max(bg_g).max(bg_b) < 20;
    let differs = |p: (u8, u8, u8, u8)| {
        if clear {
            p.3 >= 16
        } else {
            (p.3 as i32 - bg_a as i32).abs() > 24
                || (p.0 as i32 - bg_r as i32).abs() > 24
                || (p.1 as i32 - bg_g as i32).abs() > 24
                || (p.2 as i32 - bg_b as i32).abs() > 24
        }
    };

    let mut left = w as i32;
    let mut top = h as i32;
    let mut right = -1i32;
    let mut bottom = -1i32;
    // Only trim when all four corners agree on what the background is.
    if plain && !differs(at(w - 1)) && !differs(at(w * (h - 1))) && !differs(at(w * h - 1)) {
        for y in 0..h {
            for x in 0..w {
                if !differs(at(y * w + x)) {
                    continue;
                }
                let (x, y) = (x as i32, y as i32);
                left = left.min(x);
                right = right.max(x);
                top = top.min(y);
                bottom = y;
            }
        }
    }
    if right < left {
        [-1, -1, -1, -1, clear as i32]
    } else {
        [left, top, right, bottom, clear as i32]
    }
}

#[cfg(test)]
mod tests {
    use super::scan;

    /// One pixel as RGBA, laid out row by row.
    fn bitmap(w: usize, h: usize, background: [u8; 4], artwork: &[(usize, usize, [u8; 4])]) -> Vec<u8> {
        let mut pixels = vec![0u8; w * h * 4];
        for i in 0..w * h {
            pixels[i * 4..i * 4 + 4].copy_from_slice(&background);
        }
        for &(x, y, rgba) in artwork {
            pixels[(y * w + x) * 4..(y * w + x) * 4 + 4].copy_from_slice(&rgba);
        }
        pixels
    }

    #[test]
    fn transparent_background_trims_to_the_artwork() {
        let red = [255u8, 0, 0, 255];
        let pixels = bitmap(4, 4, [0, 0, 0, 0], &[(1, 1, red), (2, 1, red), (1, 2, red), (2, 2, red)]);
        assert_eq!(scan(&pixels, 4, 4), [1, 1, 2, 2, 1]);
    }

    #[test]
    fn white_background_trims_with_the_clear_flag_off() {
        let red = [255u8, 0, 0, 255];
        let white = [255u8, 255, 255, 255];
        let pixels = bitmap(4, 2, white, &[(1, 0, red), (1, 1, red)]);
        assert_eq!(scan(&pixels, 4, 2), [1, 0, 1, 1, 0]);
    }

    #[test]
    fn artwork_touching_a_corner_stops_the_trim() {
        let blue = [0u8, 0, 255, 255];
        let white = [255u8, 255, 255, 255];
        let pixels = bitmap(3, 2, white, &[(2, 1, blue)]);
        assert_eq!(scan(&pixels, 3, 2), [-1, -1, -1, -1, 0]);
    }

    #[test]
    fn near_black_background_within_the_delta_is_not_trimmed() {
        let darker = [10u8, 10, 10, 255];
        let pixels = bitmap(2, 2, [5, 5, 5, 255], &[(1, 0, darker), (0, 1, darker), (1, 1, darker)]);
        assert_eq!(scan(&pixels, 2, 2), [-1, -1, -1, -1, 0]);
    }

    #[test]
    fn a_coloured_background_is_part_of_the_logo() {
        let pixels = bitmap(2, 2, [200, 30, 30, 255], &[]);
        assert_eq!(scan(&pixels, 2, 2), [-1, -1, -1, -1, 0]);
    }

    #[test]
    fn an_alpha_change_counts_as_artwork_on_an_opaque_background() {
        let translucent = [255u8, 255, 255, 100];
        let white = [255u8, 255, 255, 255];
        let pixels = bitmap(3, 1, white, &[(1, 0, translucent)]);
        assert_eq!(scan(&pixels, 3, 1), [1, 0, 1, 0, 0]);
    }

    #[test]
    fn the_alpha_thresholds_match_kotlin() {
        // Background alpha 15 is "clear"; a pixel at 16 is already artwork.
        let edge = [0u8, 0, 0, 16];
        let pixels = bitmap(3, 2, [0, 0, 0, 15], &[(1, 0, edge), (1, 1, edge)]);
        assert_eq!(scan(&pixels, 3, 2), [1, 0, 1, 1, 1]);
    }

    #[test]
    fn a_short_buffer_is_refused() {
        let pixels = bitmap(4, 4, [0, 0, 0, 0], &[]);
        assert_eq!(scan(&pixels[..60], 4, 4), [-1, -1, -1, -1, 0]);
        assert_eq!(scan(&[], 4, 4), [-1, -1, -1, -1, 0]);
    }
}
