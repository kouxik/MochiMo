//! Compare every pixel against the last retained frame. Local checks prevent
//! small expressive changes (eyes, lips, subtitles) from disappearing in a global mean,
//! while histogram + flash + block-change metrics catch hard/dark anime cuts cleanly.
use rayon::prelude::*;

const BINS: usize = 16;

#[derive(Default)]
struct Stats {
    sum: u64,
    sum_a: u64,
    sum_b: u64,
    signed: i64,
    strong: usize,
    changed_blocks: usize,
    total_blocks: usize,
    local: bool,
    hist_a: [u32; BINS],
    hist_b: [u32; BINS],
}

impl Stats {
    fn merge(mut self, b: Self) -> Self {
        self.sum += b.sum;
        self.sum_a += b.sum_a;
        self.sum_b += b.sum_b;
        self.signed += b.signed;
        self.strong += b.strong;
        self.changed_blocks += b.changed_blocks;
        self.total_blocks += b.total_blocks;
        self.local |= b.local;
        for i in 0..BINS {
            self.hist_a[i] += b.hist_a[i];
            self.hist_b[i] += b.hist_b[i];
        }
        self
    }
}

fn plane(a: &[u8], b: &[u8], w: usize, level: f32, hist: bool) -> Stats {
    let gate = (8. + level * 4.) as u8;
    a.par_chunks(w * 8)
        .zip(b.par_chunks(w * 8))
        .map(|(a, b)| {
            let mut stats = Stats::default();
            for x in (0..w).step_by(8) {
                let mut count = 0usize;
                let mut energy = 0u32;
                let mut block_sum = 0u32;
                let mut block_px = 0u32;
                for row in (0..a.len()).step_by(w) {
                    let p = row + x;
                    let n = (w - x).min(8);
                    for (&u, &v) in a[p..p + n].iter().zip(&b[p..p + n]) {
                        let d = u.abs_diff(v);
                        stats.sum += d as u64;
                        stats.signed += u as i64 - v as i64;
                        block_sum += d as u32;
                        block_px += 1;
                        count += (d > gate) as usize;
                        energy += d.saturating_sub(gate) as u32;
                        if hist {
                            stats.sum_a += u as u64;
                            stats.sum_b += v as u64;
                            stats.hist_a[(u >> 4) as usize] += 1;
                            stats.hist_b[(v >> 4) as usize] += 1;
                        }
                    }
                }
                stats.local |= count >= 5 || energy > 150;
                stats.strong += count;
                stats.total_blocks += 1;
                if block_px > 0 && block_sum >= block_px * 26 {
                    stats.changed_blocks += 1;
                }
            }
            stats
        })
        .reduce(Stats::default, Stats::merge)
}

pub struct Check {
    pub duplicate: bool,
    pub cut: bool,
    pub changed: bool,
}

pub fn compare(a: &[u8], b: &[u8], w: usize, h: usize, level: f32) -> Check {
    if a == b {
        return Check {
            duplicate: true,
            cut: false,
            changed: false,
        };
    }
    let n = w * h;
    let (y, c) = rayon::join(
        || plane(&a[..n], &b[..n], w, level, true),
        || plane(&a[n..], &b[n..], w / 2, level, false),
    );
    let lum = y.sum as f32 / n as f32;
    let chroma = c.sum as f32 * 2. / n as f32;
    let shift = y.signed.unsigned_abs() as f32 / n as f32;
    // Permit weak, zero-mean compression noise but preserve deliberate fades and blinks.
    let duplicate = !y.local
        && !c.local
        && lum <= 1.6 * level
        && chroma <= level * 2.
        && shift <= level * 0.75
        && (y.strong + c.strong) * 1000 <= n * 2;

    let avg_a = y.sum_a as f32 / n as f32;
    let avg_b = y.sum_b as f32 / n as f32;
    let mut hist_diff = 0u64;
    for i in 0..BINS {
        hist_diff += y.hist_a[i].abs_diff(y.hist_b[i]) as u64;
    }
    let hist_l1 = hist_diff as f32 / n as f32;
    let block_frac = y.changed_blocks as f32 / y.total_blocks.max(1) as f32;
    let flash = (avg_a < 22. && avg_b > 95.)
        || (avg_a > 225. && avg_b < 140.)
        || (avg_b < 22. && avg_a > 95.)
        || (avg_b > 225. && avg_a < 140.);
    // Catch dark-to-dark cuts where mean brightness and histogram match, using 4x4 layout NCC.
    // A moving object stays positively correlated; an unrelated dark scene drops near zero/negative.
    let mut dark_cut = false;
    if lum > 14. && avg_a < 75. && avg_b < 75. {
        let mut cells_a = [0u64; 16];
        let mut cells_b = [0u64; 16];
        let mut cell_n = [0u64; 16];
        let cw = (w / 4).max(1);
        let ch = (h / 4).max(1);
        for ry in (0..h).step_by(4) {
            let cy = (ry / ch).min(3) * 4;
            let row = ry * w;
            for rx in (0..w).step_by(4) {
                let ci = cy + (rx / cw).min(3);
                let idx = row + rx;
                cells_a[ci] += a[idx] as u64;
                cells_b[ci] += b[idx] as u64;
                cell_n[ci] += 1;
            }
        }
        let mut ma = [0f32; 16];
        let mut mb = [0f32; 16];
        let mut mean_a = 0f32;
        let mut mean_b = 0f32;
        let mut valid = 0u32;
        for ci in 0..16 {
            if cell_n[ci] > 0 {
                ma[ci] = cells_a[ci] as f32 / cell_n[ci] as f32;
                mb[ci] = cells_b[ci] as f32 / cell_n[ci] as f32;
                mean_a += ma[ci];
                mean_b += mb[ci];
                valid += 1;
            }
        }
        if valid >= 4 {
            mean_a /= valid as f32;
            mean_b /= valid as f32;
            let (mut num, mut va, mut vb) = (0f32, 0f32, 0f32);
            for ci in 0..16 {
                if cell_n[ci] > 0 {
                    let da = ma[ci] - mean_a;
                    let db = mb[ci] - mean_b;
                    num += da * db;
                    va += da * da;
                    vb += db * db;
                }
            }
            if va > 40. && vb > 40. && num < 0.25 * (va * vb).sqrt() {
                dark_cut = true;
            }
        }
    }
    // Catch hard cuts, dark-to-dark scene switches, and impact flashes that melt optical flow.
    // Camera pans preserve brightness histograms, so require hist_l1 change for block_frac cuts.
    let cut = shift > 34.
        || chroma > 32.
        || (lum > 67. && shift > 16.)
        || flash
        || dark_cut
        || (hist_l1 > 0.72 && lum > 18.)
        || (lum > 48. && block_frac > 0.72 && hist_l1 > 0.25);

    Check {
        duplicate,
        cut,
        changed: true,
    }
}
