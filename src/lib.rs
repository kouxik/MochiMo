//! Streaming I420 processor. All clocks use microseconds.
mod android;

mod detect;
mod flow;
use flow::FlowWorkspace;

pub struct Engine {
    w: usize,
    h: usize,
    fps: i64,
    stretch: i64,
    mode: i32,
    threshold: f32,
    a: Vec<u8>,
    b: Vec<u8>,
    out: Vec<u8>,
    jelly_mode: i32,
    workspace: FlowWorkspace,
    has_flow: bool,
    start: i64,
    end: i64,
    index: i64,
    last: i64,
    removed: i64,
    removing: bool,
    repair_limit: i64,
    scan_only: bool,
    duplicates: i32,
    cuts: i32,
    ready: bool,
    eos_seen: bool,
    // Fused Pass-2 Cleanup (exact in-memory equivalent of running Cleanup after interpolation).
    auto_clean_thresh: f32,
    clean_a: Vec<u8>,
    clean_ready: bool,
    clean_last_pts: i64,
    clean_removed: i64,
    clean_removing: bool,
    clean_start: i64,
    clean_end: i64,
    clean_dropped: i32,
    clean_flushed: bool,
}

impl Engine {
    pub fn new(w: usize, h: usize, fps: i64, stretch: i64, mode: i32, threshold: f32) -> Self {
        assert!(w >= 16 && h >= 16 && w % 2 == 0 && h % 2 == 0 && fps > 0 && stretch > 0);
        let frame = vec![0; w * h * 3 / 2];
        let default_quality = 2; // Silky (PurrMo SmoothnessPreset.SILKY)
        Self {
            w,
            h,
            fps,
            stretch,
            mode,
            threshold,
            a: frame.clone(),
            b: frame.clone(),
            out: frame,
            jelly_mode: default_quality,
            workspace: FlowWorkspace::new(w, h, default_quality),
            has_flow: false,
            start: 0,
            end: 0,
            index: 0,
            last: 0,
            removed: 0,
            removing: false,
            repair_limit: 350_000,
            scan_only: false,
            duplicates: 0,
            cuts: 0,
            ready: false,
            eos_seen: false,
            auto_clean_thresh: 0.,
            clean_a: Vec::new(),
            clean_ready: false,
            clean_last_pts: 0,
            clean_removed: 0,
            clean_removing: false,
            clean_start: 0,
            clean_end: 0,
            clean_dropped: 0,
            clean_flushed: false,
        }
    }

    pub fn set_jelly_mode(&mut self, level: i32) {
        self.jelly_mode = level.clamp(0, 3);
        self.workspace.ensure(self.w, self.h, self.jelly_mode);
    }

    pub fn set_auto_clean(&mut self, thresh: f32) {
        if thresh > 0. && self.mode != 3 {
            self.auto_clean_thresh = thresh;
            if self.clean_a.is_empty() {
                self.clean_a = vec![0; self.w * self.h * 3 / 2];
            }
        } else {
            self.auto_clean_thresh = 0.;
        }
    }

    fn clean_accept(&mut self, raw_pts: i64, eos: bool) -> Option<i64> {
        if self.auto_clean_thresh <= 0. {
            return if eos { None } else { Some(raw_pts) };
        }
        if !self.clean_ready {
            if !eos {
                std::mem::swap(&mut self.clean_a, &mut self.out);
                self.clean_ready = true;
                self.clean_last_pts = raw_pts;
            }
            return None;
        }
        let dt = raw_pts - self.clean_last_pts;
        if dt <= 0 {
            return None;
        }
        self.clean_last_pts = raw_pts;
        if self.clean_removing {
            self.clean_removed += dt;
            self.clean_removing = false;
        }
        if !eos
            && detect::compare(
                &self.clean_a,
                &self.out,
                self.w,
                self.h,
                self.auto_clean_thresh,
            )
            .duplicate
        {
            self.clean_dropped += 1;
            self.clean_removing = true;
            return None;
        }
        self.clean_end = raw_pts - self.clean_removed;
        if self.clean_start >= self.clean_end {
            return None;
        }
        let emit = self.clean_start;
        std::mem::swap(&mut self.clean_a, &mut self.out);
        self.clean_start = self.clean_end;
        Some(emit)
    }

    pub fn flush_clean(&mut self) -> i64 {
        if self.auto_clean_thresh <= 0. || self.clean_flushed || !self.clean_ready {
            return -1;
        }
        self.clean_flushed = true;
        let end_pts = self.clean_last_pts + (1_000_000 / self.fps).max(1);
        self.clean_accept(end_pts, true).unwrap_or(-1)
    }

    fn pts(&self) -> i64 {
        self.index * 1_000_000 / self.fps
    }

    // Submit after draining the previous interval. A negative timestamp is never used as EOS.
    fn push(&mut self, pts: i64, eos: bool) {
        self.has_flow = false;
        if eos {
            self.eos_seen = true;
        }
        if !self.ready {
            if !eos {
                std::mem::swap(&mut self.a, &mut self.b);
                self.ready = true;
            }
            return;
        }
        let dt = pts - self.last;
        if dt <= 0 {
            return;
        }
        self.last = pts;
        // Subtract the duration of the dropped exposure, even on variable-rate clips.
        if self.removing {
            self.removed += dt;
            self.removing = false;
        }
        let check = if eos {
            detect::Check {
                duplicate: false,
                cut: false,
                changed: false,
            }
        } else {
            detect::compare(&self.a, &self.b, self.w, self.h, self.threshold)
        };
        if check.cut {
            self.cuts += 1;
        }
        if self.mode != 0 && check.duplicate {
            self.duplicates += 1;
            if self.mode == 2 || self.mode == 3 {
                self.removing = true;
            }
            return;
        }
        if self.scan_only {
            std::mem::swap(&mut self.a, &mut self.b);
            return;
        }
        self.end = (pts - self.removed) * self.stretch;
        // Keep intentional long holds (in Repair mode) and scene transitions sharp.
        let max_gap = if self.mode == 0 {
            1_000_000 * self.stretch
        } else {
            self.repair_limit * self.stretch
        };
        let needs_gap = self.mode != 3
            && check.changed
            && !check.cut
            && self.end - self.start <= max_gap
            && (self.index + i64::from(self.pts() == self.start)) * 1_000_000 / self.fps < self.end;
        if needs_gap {
            self.workspace.ensure(self.w, self.h, self.jelly_mode);
            self.workspace.compute(&self.a, &self.b);
            self.has_flow = true;
        }
    }

    fn render_flow(&mut self, t: f32) {
        if !self.has_flow {
            self.out.copy_from_slice(&self.a);
            return;
        }
        self.workspace.render(&self.a, &self.b, &mut self.out, t);
    }

    fn next(&mut self) -> i64 {
        // Cleanup only emits each retained exposure once, at its compressed source PTS.
        if self.mode == 3 {
            if self.start >= self.end {
                return -1;
            }
            let pts = self.start;
            self.out.copy_from_slice(&self.a);
            std::mem::swap(&mut self.a, &mut self.b);
            self.start = self.end;
            return pts;
        }
        loop {
            let pts = self.pts();
            if pts >= self.end {
                if self.end > self.start {
                    std::mem::swap(&mut self.a, &mut self.b);
                    self.start = self.end;
                }
                return -1;
            }
            self.index += 1;
            let mut is_static_a = false;
            if pts > self.start {
                let t = (pts - self.start) as f32 / (self.end - self.start) as f32;
                if t >= 0.985 && !self.eos_seen {
                    self.out.copy_from_slice(&self.b);
                } else if t <= 0.015 || self.eos_seen {
                    self.out.copy_from_slice(&self.a);
                    is_static_a = self.eos_seen;
                } else if self.has_flow {
                    self.render_flow(t);
                } else {
                    self.out.copy_from_slice(&self.a);
                    is_static_a = true;
                }
            } else {
                self.out.copy_from_slice(&self.a);
                is_static_a = !self.has_flow;
            }

            if self.auto_clean_thresh <= 0. {
                return pts;
            }
            let emit = self.clean_accept(pts, false);
            // Fast O(1) collapse: when flow is absent (cut / long hold / unreliable match),
            // every remaining subframe in [pts, self.end) is byte-identical to self.a.
            if is_static_a && self.clean_ready {
                let mut skipped = 0i32;
                let mut last_skip_pts = self.clean_last_pts;
                while self.pts() < self.end {
                    let sp = self.pts();
                    if sp > last_skip_pts {
                        last_skip_pts = sp;
                        skipped += 1;
                    }
                    self.index += 1;
                }
                if skipped > 0 {
                    let extra_dt = last_skip_pts - self.clean_last_pts;
                    if extra_dt > 0 {
                        if self.clean_removing {
                            self.clean_removed += extra_dt;
                        } else {
                            let step = (1_000_000 / self.fps).max(1);
                            self.clean_removed += (extra_dt - step).max(0);
                            self.clean_removing = true;
                        }
                        self.clean_last_pts = last_skip_pts;
                    }
                    self.clean_dropped += skipped;
                }
            }
            if let Some(clean_pts) = emit {
                return clean_pts;
            }
        }
    }

    fn plane(&self, p: usize) -> (usize, usize, usize) {
        let n = self.w * self.h;
        if p == 0 {
            (0, self.w, self.h)
        } else {
            (n + (p - 1) * n / 4, self.w / 2, self.h / 2)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn run(mode: i32, speed: i64) -> (Vec<i64>, i32) {
        let mut e = Engine::new(64, 48, 60, speed, mode, 0.65);
        let mut pts = vec![];
        for (i, color) in [16, 16, 200, 200, 0].into_iter().enumerate() {
            e.b.fill(color);
            e.push(i as i64 * 50_000, i == 4);
            loop {
                let p = e.next();
                if p < 0 {
                    break;
                }
                pts.push(p);
                assert!(e.out.iter().all(|&x| x == 16) || e.out.iter().all(|&x| x == 200));
            }
        }
        (pts, e.duplicates)
    }
    #[test]
    fn remove_shortens_time() {
        let (p, d) = run(2, 1);
        assert_eq!((p.len(), d), (6, 2))
    }
    #[test]
    fn repair_preserves_cuts_and_duration() {
        let (p, d) = run(1, 1);
        assert_eq!((p.len(), d), (12, 2))
    }
    #[test]
    fn quarter_speed() {
        let (p, d) = run(0, 4);
        assert_eq!((p.len(), d), (48, 0));
        assert!(p.windows(2).all(|x| x[1] > x[0]))
    }
    #[test]
    fn motion() {
        let mut e = Engine::new(96, 64, 20, 1, 1, 0.65);
        // A textured rectangle translates four pixels after a repeated exposure.
        for (t, offset) in [(0, 0), (50000, 0), (100000, 4)] {
            e.b.fill(16);
            for y in 18..46 {
                for x in 22..66 {
                    e.b[y * 96 + x + offset] = 60 + ((x * 7 + y * 5 + x * y) % 80) as u8;
                }
            }
            e.push(t, false);
        }
        assert_eq!(e.duplicates, 1);
        assert_eq!(e.next(), 0);
        assert_eq!(e.next(), 50000);
        for y in 28..36 {
            for x in 38..56 {
                let i = y * 96 + x;
                assert_eq!(e.out[i], e.a[i - 2]);
            }
        }
        assert_eq!(e.next(), -1);
    }
    #[test]
    fn hold() {
        let mut e = Engine::new(34, 22, 30, 1, 1, 0.65);
        e.push(0, false);
        e.b.fill(5);
        e.push(600000, false);
        assert!(!e.has_flow);
    }
    #[test]
    fn small_uneven_grid() {
        let mut e = Engine::new(34, 22, 30, 1, 1, 0.65);
        e.push(0, false);
        e.b.fill(5);
        e.push(200000, false);
        assert_eq!(e.next(), 0);
        assert_eq!(e.next(), 33333);
        assert!(e.out.iter().all(|&v| v == 1));
    }
    #[test]
    fn dark_cut_and_flash_detected() {
        let w = 96;
        let h = 64;
        let n = w * h;
        let mut a = vec![128u8; n * 3 / 2];
        let mut b = vec![128u8; n * 3 / 2];
        // Same mean brightness (~32) on both frames, completely different scene layout (dark-to-dark cut).
        for y in 0..h {
            for x in 0..w {
                a[y * w + x] = if x < w / 2 { 10 } else { 54 };
                b[y * w + x] = if y < h / 2 { 8 } else { 56 };
            }
        }
        assert!(detect::compare(&a, &b, w, h, 0.65).cut);
        // White flash impact frame.
        let mut dark = vec![15u8; n * 3 / 2];
        let mut flash = vec![240u8; n * 3 / 2];
        dark[n..].fill(128);
        flash[n..].fill(128);
        assert!(detect::compare(&dark, &flash, w, h, 0.65).cut);
    }
    #[test]
    fn fused_auto_clean_matches_two_pass() {
        let make_frame = |shift: usize, color: u8| {
            let mut f = vec![30u8; 96 * 64 * 3 / 2];
            f[96 * 64..].fill(128);
            for y in 16..48 {
                for x in 12..44 {
                    f[y * 96 + (x + shift).min(95)] = color;
                }
            }
            f
        };
        let inputs = vec![
            (0i64, make_frame(0, 120)),
            (41_666, make_frame(0, 120)),  // dup
            (83_333, make_frame(8, 120)),  // move
            (125_000, make_frame(8, 120)), // dup
            (166_666, make_frame(8, 120)), // dup
            (208_333, make_frame(16, 120)), // move
            (250_000, make_frame(16, 220)), // cut/flash hold test
            (291_666, make_frame(0, 0)),    // EOS marker
        ];

        // Manual Pass 1: Both + Remove + Extreme(3.0) + 1/8x + 240 fps
        let mut p1 = Engine::new(96, 64, 240, 8, 2, 3.0);
        let mut mid = Vec::new();
        for (idx, (pts, img)) in inputs.iter().enumerate() {
            p1.b.copy_from_slice(img);
            p1.push(*pts, idx + 1 == inputs.len());
            loop {
                let t = p1.next();
                if t < 0 {
                    break;
                }
                mid.push((t, p1.out.clone()));
            }
        }
        // Manual Pass 2: Cleanup + High(1.8)
        let end_pts = mid.last().unwrap().0 + (1_000_000 / 240);
        let mut p2b = Engine::new(96, 64, 240, 1, 3, 1.8);
        let mut manual_pts = Vec::new();
        for (pts, img) in &mid {
            p2b.b.copy_from_slice(img);
            p2b.push(*pts, false);
            loop {
                let t = p2b.next();
                if t < 0 {
                    break;
                }
                manual_pts.push((t, p2b.out[0], p2b.out[32 * 96 + 30]));
            }
        }
        p2b.push(end_pts, true);
        loop {
            let t = p2b.next();
            if t < 0 {
                break;
            }
            manual_pts.push((t, p2b.out[0], p2b.out[32 * 96 + 30]));
        }

        // Fused 1-pass: identical settings + set_auto_clean(1.8)
        let mut fused = Engine::new(96, 64, 240, 8, 2, 3.0);
        fused.set_auto_clean(1.8);
        let mut fused_pts = Vec::new();
        for (idx, (pts, img)) in inputs.iter().enumerate() {
            fused.b.copy_from_slice(img);
            fused.push(*pts, idx + 1 == inputs.len());
            loop {
                let t = fused.next();
                if t < 0 {
                    break;
                }
                fused_pts.push((t, fused.out[0], fused.out[32 * 96 + 30]));
            }
        }
        let last = fused.flush_clean();
        if last >= 0 {
            fused_pts.push((last, fused.out[0], fused.out[32 * 96 + 30]));
        }

        assert!(fused.clean_dropped > 0);
        assert!(fused_pts.len() < mid.len(), "auto-clean must collapse dead frames");
        assert_eq!(fused_pts, manual_pts, "fused 1-pass must match manual 2-pass exactly");
    }
}
#[cfg(test)]
mod quality;
