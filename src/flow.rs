// MochiMo optical-flow engine based on PurrMo's DenseOpticalFlow & ZeroCopyGpuShaders
// Copyright (C) 2026 Kuldeep Dilliwar (https://github.com/Kuldeep-Dilliwar/PurrMo)
// Rust port & integration modifications (C) 2026 MochiMo contributors.
//
// Licensed under the GNU General Public License v3.0 (GPL-3.0).
// You may redistribute and/or modify this file under the terms of the GPL-3.0;
// see https://www.gnu.org/licenses/gpl-3.0.html for details.

//! Coarse-to-fine pyramidal DIS (Dense Inverse Search) optical flow solver with:
//!  1. Pre-allocated, zero-churn [`FlowWorkspace`] reused across consecutive frames.
//!  2. 2D Integral Image (`f64`) structure tensors for O(1) 4-tap 2x2 Hessian lookups.
//!  3. Multi-core Rayon parallel Inverse-Compositional Lucas-Kanade patch solving and
//!     row-partitioned inverse-photometric densification.
//!  4. Separable `[1, 2, 1] / 4` flow smoothing matching PurrMo's `DenseOpticalFlow.kt`.
//!  5. Fast parallel bidirectional pull-warp supporting both linear blending (PurrMo
//!     `EglWarpingRenderer`) and occlusion-aware `smoothstep` blending (PurrMo
//!     `ZeroCopyGpuShaders.BIDIRECTIONAL_WARP_FRAG`).

use rayon::prelude::*;

/// Quality presets matching PurrMo's `SmoothnessPreset` plus an `Ultra` tier matching
/// `ZeroCopyGpuConfig.SILKY` working resolution (400 px long side).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) struct FlowPreset {
    pub id: i32,
    pub max_flow_dim: usize,
    pub pyramid_levels: usize,
    pub patch_radius: usize,
    pub iterations: usize,
    pub smoothing_passes: usize,
    pub occlusion_aware: bool,
}

impl FlowPreset {
    pub fn from_mode(mode: i32) -> Self {
        match mode.clamp(0, 3) {
            // PurrMo SmoothnessPreset.FAST
            0 => Self {
                id: 0,
                max_flow_dim: 144,
                pyramid_levels: 3,
                patch_radius: 3,
                iterations: 2,
                smoothing_passes: 1,
                occlusion_aware: false,
            },
            // PurrMo SmoothnessPreset.BALANCED
            1 => Self {
                id: 1,
                max_flow_dim: 208,
                pyramid_levels: 3,
                patch_radius: 4,
                iterations: 3,
                smoothing_passes: 2,
                occlusion_aware: false,
            },
            // PurrMo SmoothnessPreset.SILKY (default) + occlusion-aware warp
            2 => Self {
                id: 2,
                max_flow_dim: 288,
                pyramid_levels: 4,
                patch_radius: 4,
                iterations: 4,
                smoothing_passes: 3,
                occlusion_aware: true,
            },
            // Ultra: PurrMo ZeroCopy SILKY grid (400 px) with 5 pyramid levels
            _ => Self {
                id: 3,
                max_flow_dim: 400,
                pyramid_levels: 5,
                patch_radius: 4,
                iterations: 5,
                smoothing_passes: 2,
                occlusion_aware: true,
            },
        }
    }
}

struct LevelBuffers {
    width: usize,
    height: usize,
    prev: Vec<f32>,
    curr: Vec<f32>,
    ix: Vec<f32>,
    iy: Vec<f32>,
    // (width + 1) x (height + 1) integral images for O(1) patch structure tensors.
    // f64 avoids catastrophic cancellation on high-contrast cel ink transitions.
    int_stride: usize,
    int_ixx: Vec<f64>,
    int_ixy: Vec<f64>,
    int_iyy: Vec<f64>,
    flow_u: Vec<f32>,
    flow_v: Vec<f32>,
    accum_u: Vec<f32>,
    accum_v: Vec<f32>,
    accum_w: Vec<f32>,
    smooth_tmp: Vec<f32>,
    patch_xs: Vec<usize>,
    patch_ys: Vec<usize>,
    patch_grid_w: usize,
    patch_grid_h: usize,
    patch_flow_u: Vec<f32>,
    patch_flow_v: Vec<f32>,
}

impl LevelBuffers {
    fn new(width: usize, height: usize, patch_radius: usize) -> Self {
        let size = width * height;
        let int_stride = width + 1;
        let int_size = int_stride * (height + 1);
        let stride = patch_radius.max(2);
        let mut patch_xs = Vec::new();
        let mut px = patch_radius;
        while px + patch_radius < width {
            patch_xs.push(px);
            px += stride;
        }
        let mut patch_ys = Vec::new();
        let mut py = patch_radius;
        while py + patch_radius < height {
            patch_ys.push(py);
            py += stride;
        }
        let patch_grid_w = patch_xs.len();
        let patch_grid_h = patch_ys.len();
        let total_patches = (patch_grid_w * patch_grid_h).max(1);
        Self {
            width,
            height,
            prev: vec![0.; size],
            curr: vec![0.; size],
            ix: vec![0.; size],
            iy: vec![0.; size],
            int_stride,
            int_ixx: vec![0.; int_size],
            int_ixy: vec![0.; int_size],
            int_iyy: vec![0.; int_size],
            flow_u: vec![0.; size],
            flow_v: vec![0.; size],
            accum_u: vec![0.; size],
            accum_v: vec![0.; size],
            accum_w: vec![0.; size],
            smooth_tmp: vec![0.; size],
            patch_xs,
            patch_ys,
            patch_grid_w,
            patch_grid_h,
            patch_flow_u: vec![0.; total_patches],
            patch_flow_v: vec![0.; total_patches],
        }
    }
}

/// Pre-allocated, zero-churn workspace implementing PurrMo's `DenseOpticalFlow` in Rust.
pub(super) struct FlowWorkspace {
    frame_w: usize,
    frame_h: usize,
    preset: FlowPreset,
    pub base_w: usize,
    pub base_h: usize,
    levels: Vec<LevelBuffers>,
    /// Final dense flow vectors in full-frame pixel units (`base_w * base_h`).
    pub flow_u: Vec<f32>,
    pub flow_v: Vec<f32>,
    /// Precomputed horizontal flow lookup tables (zero per-row coordinate math in render).
    gx_y: Vec<(usize, usize, f32)>,
    gx_c: Vec<(usize, usize, f32)>,
    /// Verified integer uniform camera pan fast path (`None` for non-pan scenes).
    pub global_pan: Option<(i32, i32)>,
}

impl FlowWorkspace {
    pub fn compute_base_dims(frame_w: usize, frame_h: usize, preset: FlowPreset) -> (usize, usize) {
        let max_dim = frame_w.max(frame_h);
        let scale = if max_dim > preset.max_flow_dim {
            preset.max_flow_dim as f32 / max_dim as f32
        } else {
            1.0
        };
        let base_w = (((frame_w as f32 * scale).round() as usize) & !1).max(24);
        let base_h = (((frame_h as f32 * scale).round() as usize) & !1).max(24);
        (base_w, base_h)
    }

    pub fn new(frame_w: usize, frame_h: usize, quality: i32) -> Self {
        let preset = FlowPreset::from_mode(quality);
        let (base_w, base_h) = Self::compute_base_dims(frame_w, frame_h, preset);
        let mut levels = Vec::with_capacity(preset.pyramid_levels);
        let mut w = base_w;
        let mut h = base_h;
        for lvl in 0..preset.pyramid_levels {
            if lvl > 0 {
                w /= 2;
                h /= 2;
                if w < 20 || h < 20 {
                    break;
                }
            }
            levels.push(LevelBuffers::new(w, h, preset.patch_radius));
        }
        let base_size = base_w * base_h;
        let gx_y = build_gx_lut(frame_w, base_w);
        let gx_c = build_gx_lut(frame_w / 2, base_w);
        Self {
            frame_w,
            frame_h,
            preset,
            base_w,
            base_h,
            levels,
            flow_u: vec![0.; base_size],
            flow_v: vec![0.; base_size],
            gx_y,
            gx_c,
            global_pan: None,
        }
    }

    pub fn ensure(&mut self, frame_w: usize, frame_h: usize, quality: i32) {
        let preset = FlowPreset::from_mode(quality);
        if self.frame_w != frame_w || self.frame_h != frame_h || self.preset.id != preset.id {
            *self = Self::new(frame_w, frame_h, quality);
        }
    }

    /// Computes dense forward flow `prev -> curr` in full-frame pixel units without heap churn.
    pub fn compute(&mut self, prev_i420: &[u8], curr_i420: &[u8]) {
        let fw = self.frame_w;
        let fh = self.frame_h;
        let n = fw * fh;
        let prev_y = &prev_i420[..n];
        let curr_y = &curr_i420[..n];
        let base_w = self.base_w;
        let base_h = self.base_h;
        self.global_pan = None;

        // Level 0: bilinearly downsample full-res u8 luma directly into base grid floats [0..255].
        {
            let l0 = &mut self.levels[0];
            downsample_u8_into(prev_y, fw, fh, &mut l0.prev, base_w, base_h);
            downsample_u8_into(curr_y, fw, fh, &mut l0.curr, base_w, base_h);
        }

        // Build 2x2 box-averaged image pyramid in-place (level 0 = finest, last = coarsest).
        let num_levels = self.levels.len();
        for lvl in 1..num_levels {
            let (left, right) = self.levels.split_at_mut(lvl);
            let finer = &left[lvl - 1];
            let coarser = &mut right[0];
            downsample_half_into(
                &finer.prev,
                finer.width,
                finer.height,
                &mut coarser.prev,
                coarser.width,
                coarser.height,
            );
            downsample_half_into(
                &finer.curr,
                finer.width,
                finer.height,
                &mut coarser.curr,
                coarser.width,
                coarser.height,
            );
        }

        // Tiny coarsest-level integer/half-pixel search seed:
        // prevents periodic/large-motion aliasing collapse before PurrMo DIS refinement.
        coarsest_block_seed(&mut self.levels[num_levels - 1]);

        let patch_radius = self.preset.patch_radius;
        let iterations = self.preset.iterations;
        let smoothing_passes = self.preset.smoothing_passes;

        for lvl in (0..num_levels).rev() {
            if lvl + 1 < num_levels {
                let (left, right) = self.levels.split_at_mut(lvl + 1);
                let dst = &mut left[lvl];
                let src = &right[0];
                upsample_flow_into(
                    &src.flow_u,
                    &src.flow_v,
                    src.width,
                    src.height,
                    &mut dst.flow_u,
                    &mut dst.flow_v,
                    dst.width,
                    dst.height,
                );
            }

            let level = &mut self.levels[lvl];
            refine_level_dis_turbo(level, patch_radius, iterations);
            for _ in 0..smoothing_passes {
                box_smooth_in_place(&mut level.flow_u, &mut level.smooth_tmp, level.width, level.height);
                box_smooth_in_place(&mut level.flow_v, &mut level.smooth_tmp, level.width, level.height);
            }
        }

        // Convert flow vectors from working pyramid grid to full-frame pixel units.
        let scale_x = fw as f32 / base_w as f32;
        let scale_y = fh as f32 / base_h as f32;
        let max_shift_x = fw as f32 * 0.22;
        let max_shift_y = fh as f32 * 0.22;
        let finest_u = &self.levels[0].flow_u;
        let finest_v = &self.levels[0].flow_v;
        for i in 0..(base_w * base_h) {
            self.flow_u[i] = (finest_u[i] * scale_x).clamp(-max_shift_x, max_shift_x);
            self.flow_v[i] = (finest_v[i] * scale_y).clamp(-max_shift_y, max_shift_y);
        }

        // Verified uniform camera pan fast path (~0.2 ms): keeps anime pans at 0.000 MAE.
        self.global_pan = detect_global_pan(
            prev_y,
            curr_y,
            fw,
            fh,
            &self.flow_u,
            &self.flow_v,
            base_w,
            base_h,
        );
    }

    /// Parallel bidirectional pull-warp of I420 frames `a -> b` at `t in (0, 1)`.
    /// Mirrors PurrMo's `EglWarpingRenderer` (linear mix on Fast/Balanced) and
    /// `ZeroCopyGpuShaders.BIDIRECTIONAL_WARP_FRAG` (occlusion-aware blend on Silky/Ultra).
    pub fn render(&self, a: &[u8], b: &[u8], out: &mut [u8], t: f32) {
        if let Some((dx, dy)) = self.global_pan {
            render_pan(a, b, out, self.frame_w, self.frame_h, dx, dy, t);
            return;
        }
        let w = self.frame_w;
        let h = self.frame_h;
        let n = w * h;
        let cw = w / 2;
        let ch = h / 2;
        let cn = cw * ch;
        let bw = self.base_w;
        let bh = self.base_h;
        let fu = &self.flow_u;
        let fv = &self.flow_v;
        let sy_scale = bh as f32 / h as f32;
        let alpha_a = 1.0 - t;
        let occ_aware = self.preset.occlusion_aware;
        let closer_bias = if t < 0.5 { 0.0f32 } else { 1.0f32 };
        let max_x = (w - 1) as f32;
        let max_y = (h - 1) as f32;
        let gx_y = &self.gx_y;
        let gx_c = &self.gx_c;

        // Y plane with precomputed horizontal flow LUT & fast branchless interior bilinear taps.
        let ay_src = &a[..n];
        let by_src = &b[..n];
        out[..n].par_chunks_mut(w).enumerate().for_each(|(y, row)| {
            let fy = y as f32;
            let fgy = ((fy + 0.5) * sy_scale - 0.5).clamp(0., (bh - 1) as f32);
            let gy0 = fgy as usize;
            let gy1 = (gy0 + 1).min(bh - 1);
            let gfy = fgy - gy0 as f32;
            let gr0 = gy0 * bw;
            let gr1 = gy1 * bw;
            for (x, dst) in row.iter_mut().enumerate() {
                let (gx0, gx1, gfx) = gx_y[x];
                let ux = bilerp_pre(fu, gr0, gr1, gx0, gx1, gfx, gfy);
                let vy = bilerp_pre(fv, gr0, gr1, gx0, gx1, gfx, gfy);
                let fx = x as f32;
                let p = sample_u8_fast(ay_src, w, h, max_x, max_y, fx - t * ux, fy - t * vy);
                let q = sample_u8_fast(
                    by_src,
                    w,
                    h,
                    max_x,
                    max_y,
                    fx + alpha_a * ux,
                    fy + alpha_a * vy,
                );
                let bt = if occ_aware {
                    let mismatch = (p - q).abs() * (1.0 / 255.0);
                    let s = ((mismatch - 0.11) * (1.0 / 0.23)).clamp(0.0, 1.0);
                    let occl = s * s * (3.0 - 2.0 * s);
                    t + occl * 0.55 * (closer_bias - t)
                } else {
                    t
                };
                *dst = (p + bt * (q - p) + 0.5) as u8;
            }
        });

        // U and V planes reusing the same smooth flow field (scaled by 0.5 for 4:2:0 chroma).
        let (ua, va) = (&a[n..n + cn], &a[n + cn..n + cn * 2]);
        let (ub, vb) = (&b[n..n + cn], &b[n + cn..n + cn * 2]);
        let (out_u, out_v) = out[n..n + cn * 2].split_at_mut(cn);
        let csy_scale = bh as f32 / ch as f32;
        let cmax_x = (cw - 1) as f32;
        let cmax_y = (ch - 1) as f32;
        let lt = t * 0.5;
        let rt = alpha_a * 0.5;

        for (dst_plane, pa, pb) in [(out_u, ua, ub), (out_v, va, vb)] {
            dst_plane.par_chunks_mut(cw).enumerate().for_each(|(y, row)| {
                let fy = y as f32;
                let fgy = ((fy + 0.5) * csy_scale - 0.5).clamp(0., (bh - 1) as f32);
                let gy0 = fgy as usize;
                let gy1 = (gy0 + 1).min(bh - 1);
                let gfy = fgy - gy0 as f32;
                let gr0 = gy0 * bw;
                let gr1 = gy1 * bw;
                for (x, dst) in row.iter_mut().enumerate() {
                    let (gx0, gx1, gfx) = gx_c[x];
                    let ux = bilerp_pre(fu, gr0, gr1, gx0, gx1, gfx, gfy);
                    let vy = bilerp_pre(fv, gr0, gr1, gx0, gx1, gfx, gfy);
                    let fx = x as f32;
                    let p = sample_u8_fast(pa, cw, ch, cmax_x, cmax_y, fx - lt * ux, fy - lt * vy);
                    let q = sample_u8_fast(pb, cw, ch, cmax_x, cmax_y, fx + rt * ux, fy + rt * vy);
                    *dst = (p + t * (q - p) + 0.5) as u8;
                }
            });
        }
    }
}

fn build_gx_lut(out_w: usize, base_w: usize) -> Vec<(usize, usize, f32)> {
    let sx_scale = base_w as f32 / out_w as f32;
    let max_b = (base_w - 1) as f32;
    (0..out_w)
        .map(|x| {
            let fgx = ((x as f32 + 0.5) * sx_scale - 0.5).clamp(0., max_b);
            let gx0 = fgx as usize;
            let gx1 = (gx0 + 1).min(base_w - 1);
            (gx0, gx1, fgx - gx0 as f32)
        })
        .collect()
}

fn render_pan(a: &[u8], b: &[u8], out: &mut [u8], fw: usize, fh: usize, dx: i32, dy: i32, t: f32) {
    let (fx, fy) = (dx as f32, dy as f32);
    let n = fw * fh;
    let cn = (fw / 2) * (fh / 2);
    let planes: [(usize, usize, usize, f32); 3] = [
        (0, fw, fh, 1.0),
        (n, fw / 2, fh / 2, 0.5),
        (n + cn, fw / 2, fh / 2, 0.5),
    ];
    for (off, w, h, inv_s) in planes {
        let pa = &a[off..off + w * h];
        let pb = &b[off..off + w * h];
        let l = t * inv_s;
        let r = (1.0 - t) * inv_s;
        let max_x = (w - 1) as f32;
        let max_y = (h - 1) as f32;
        out[off..off + w * h]
            .par_chunks_mut(w)
            .enumerate()
            .for_each(|(y, row)| {
                let py = y as f32;
                let ay = py - l * fy;
                let by = py + r * fy;
                let out_ay = ay < 0. || ay > max_y;
                let out_by = by < 0. || by > max_y;
                for (x, d) in row.iter_mut().enumerate() {
                    let px = x as f32;
                    let ax = px - l * fx;
                    let bx = px + r * fx;
                    let out_a = out_ay || ax < 0. || ax > max_x;
                    let out_b = out_by || bx < 0. || bx > max_x;
                    let val = if out_a {
                        sample_u8_fast(pb, w, h, max_x, max_y, bx, by)
                    } else if out_b {
                        sample_u8_fast(pa, w, h, max_x, max_y, ax, ay)
                    } else {
                        let p = sample_u8_fast(pa, w, h, max_x, max_y, ax, ay);
                        let q = sample_u8_fast(pb, w, h, max_x, max_y, bx, by);
                        p + t * (q - p)
                    };
                    *d = (val + 0.5) as u8;
                }
            });
    }
}

// Fast integer block-search initializer on the tiny coarsest pyramid level (~0.1 ms).
// Solves large/periodic motions (16-64 px) that pure Gauss-Newton LK would otherwise alias.
fn coarsest_block_seed(lvl: &mut LevelBuffers) {
    let w = lvl.width;
    let h = lvl.height;
    let prev = &lvl.prev;
    let curr = &lvl.curr;
    lvl.flow_u.fill(0.);
    lvl.flow_v.fill(0.);
    let r_patch = 3isize; // 7x7 patch resists periodic aliasing at coarse pyramid scales
    let r_search = if w <= 80 { 11isize } else { 6isize };
    let step = if w >= 60 { 4usize } else { 3usize };

    for y in (0..h).step_by(step) {
        for x in (0..w).step_by(step) {
            let mut min_p = 255f32;
            let mut max_p = 0f32;
            let mut zero_sad = 0f32;
            for py in -r_patch..=r_patch {
                let yy = (y as isize + py).clamp(0, h as isize - 1) as usize * w;
                for px in -r_patch..=r_patch {
                    let xx = (x as isize + px).clamp(0, w as isize - 1) as usize;
                    let v = prev[yy + xx];
                    if v < min_p {
                        min_p = v;
                    }
                    if v > max_p {
                        max_p = v;
                    }
                    zero_sad += (v - curr[yy + xx]).abs();
                }
            }
            if max_p - min_p < 8.0 {
                continue;
            }
            let mut best_dx = 0f32;
            let mut best_dy = 0f32;
            let mut best_sad = zero_sad;
            let mut best_score = zero_sad;
            for dy in -r_search..=r_search {
                let ty = y as isize + dy;
                if ty < r_patch || ty + r_patch + 1 >= h as isize {
                    continue;
                }
                for dx in -r_search..=r_search {
                    if dx == 0 && dy == 0 {
                        continue;
                    }
                    let tx = x as isize + dx;
                    if tx < r_patch || tx + r_patch + 1 >= w as isize {
                        continue;
                    }
                    let (mut sad0, mut sadx, mut sady) = (0f32, 0f32, 0f32);
                    for py in -r_patch..=r_patch {
                        let r0 = (y as isize + py).clamp(0, h as isize - 1) as usize * w;
                        let r1 = (ty + py) as usize * w;
                        let r1d = r1 + w;
                        for px in -r_patch..=r_patch {
                            let x0 = (x as isize + px).clamp(0, w as isize - 1) as usize;
                            let x1 = (tx + px) as usize;
                            let pv = prev[r0 + x0];
                            let cv = curr[r1 + x1];
                            sad0 += (pv - cv).abs();
                            sadx += (pv - 0.5 * (cv + curr[r1 + x1 + 1])).abs();
                            sady += (pv - 0.5 * (cv + curr[r1d + x1])).abs();
                            if sad0 >= best_score && sadx >= best_score && sady >= best_score {
                                break;
                            }
                        }
                        if sad0 >= best_score && sadx >= best_score && sady >= best_score {
                            break;
                        }
                    }
                    // Gentle tie-break prior avoids jumping to equal-SAD periodic twins on tiny shifts.
                    for (s, fdx, fdy) in [
                        (sad0, dx as f32, dy as f32),
                        (sadx, dx as f32 + 0.5, dy as f32),
                        (sady, dx as f32, dy as f32 + 0.5),
                    ] {
                        let score = s + 4.0 * (fdx.abs() + fdy.abs());
                        if score < best_score {
                            best_score = score;
                            best_sad = s;
                            best_dx = fdx;
                            best_dy = fdy;
                        }
                    }
                }
            }
            if best_sad * 1.15 + 25.0 >= zero_sad {
                best_dx = 0.0;
                best_dy = 0.0;
            }
            for oy in 0..step {
                let yy = y + oy;
                if yy >= h {
                    break;
                }
                let row = yy * w;
                for ox in 0..step {
                    let xx = x + ox;
                    if xx >= w {
                        break;
                    }
                    lvl.flow_u[row + xx] = best_dx;
                    lvl.flow_v[row + xx] = best_dy;
                }
            }
        }
    }
}

// Fast median-seeded global camera pan detector verified against full-resolution frames.
fn detect_global_pan(
    a: &[u8],
    b: &[u8],
    fw: usize,
    fh: usize,
    fu: &[f32],
    fv: &[f32],
    bw: usize,
    bh: usize,
) -> Option<(i32, i32)> {
    let mut xs = Vec::with_capacity(256);
    let mut ys = Vec::with_capacity(256);
    let sy = (bh / 16).max(1);
    let sx = (bw / 16).max(1);
    let mut total = 0usize;
    for y in (2..bh.saturating_sub(2)).step_by(sy) {
        let row = y * bw;
        for x in (2..bw.saturating_sub(2)).step_by(sx) {
            let u = fu[row + x];
            let v = fv[row + x];
            total += 1;
            if u.abs() >= 0.5 || v.abs() >= 0.5 {
                xs.push(u);
                ys.push(v);
            }
        }
    }
    if xs.len() < 5 || xs.len() * 2 < total.max(1) {
        return None;
    }
    let mid = xs.len() / 2;
    xs.select_nth_unstable_by(mid, |p, q| p.total_cmp(q));
    ys.select_nth_unstable_by(mid, |p, q| p.total_cmp(q));
    let mut cands = Vec::with_capacity(6);
    cands.push((xs[mid].round() as i32, ys[mid].round() as i32));
    for (px, py) in [
        (bw / 2, bh / 2),
        (bw / 3, bh / 3),
        (bw * 2 / 3, bh / 3),
        (bw / 3, bh * 2 / 3),
        (bw * 2 / 3, bh * 2 / 3),
    ] {
        let i = py * bw + px;
        let cx = fu[i].round() as i32;
        let cy = fv[i].round() as i32;
        if (cx != 0 || cy != 0)
            && !cands
                .iter()
                .any(|&(ox, oy)| (ox - cx).abs() <= 2 && (oy - cy).abs() <= 2)
        {
            cands.push((cx, cy));
        }
    }
    let (mut winner, mut best_err) = (None, f32::MAX);
    for (bx, by) in cands {
        if bx == 0 && by == 0 {
            continue;
        }
        for dy in by - 2..=by + 2 {
            for dx in bx - 2..=bx + 2 {
                if dx.unsigned_abs() as usize > fw / 2 || dy.unsigned_abs() as usize > fh / 2 {
                    continue;
                }
                let (mut moved, mut still, mut cnt) = (0u64, 0u64, 0u64);
                let x0 = (-dx).max(0) as usize;
                let x1 = fw - dx.max(0) as usize;
                for r in ((-dy).max(0) as usize..fh - dy.max(0) as usize).step_by(6) {
                    let ri = r * fw;
                    let ro = (r as i32 + dy) as usize * fw;
                    for c in (x0 + r % 6..x1).step_by(6) {
                        let i = ri + c;
                        let j = ro + (c as i32 + dx) as usize;
                        moved += a[i].abs_diff(b[j]).min(36) as u64;
                        still += a[i].abs_diff(b[i]).min(36) as u64;
                        cnt += 1;
                    }
                }
                if cnt == 0 {
                    continue;
                }
                let err = moved as f32 / cnt as f32;
                if err < best_err {
                    best_err = err;
                    if err < 1.8 && moved * 3 < still {
                        winner = Some((dx, dy));
                    }
                }
            }
        }
    }
    winner
}

#[inline]
fn sample_u8_fast(img: &[u8], w: usize, h: usize, max_x: f32, max_y: f32, x: f32, y: f32) -> f32 {
    if x >= 0.0 && y >= 0.0 && x < max_x && y < max_y {
        let x0 = x as usize;
        let y0 = y as usize;
        let fx = x - x0 as f32;
        let fy = y - y0 as f32;
        let r0 = y0 * w + x0;
        let r1 = r0 + w;
        let a0 = img[r0] as f32;
        let top = a0 + fx * (img[r0 + 1] as f32 - a0);
        let b0 = img[r1] as f32;
        let bot = b0 + fx * (img[r1 + 1] as f32 - b0);
        return top + fy * (bot - top);
    }
    sample_u8(img, w, h, x, y)
}

#[inline]
fn bilerp_pre(img: &[f32], r0: usize, r1: usize, x0: usize, x1: usize, fx: f32, fy: f32) -> f32 {
    let t0 = img[r0 + x0];
    let top = t0 + fx * (img[r0 + x1] - t0);
    let b0 = img[r1 + x0];
    let bot = b0 + fx * (img[r1 + x1] - b0);
    top + fy * (bot - top)
}

#[inline]
fn sample_f32(img: &[f32], w: usize, h: usize, x: f32, y: f32) -> f32 {
    let cx = x.clamp(0., (w - 1) as f32);
    let cy = y.clamp(0., (h - 1) as f32);
    let x0 = cx as usize;
    let y0 = cy as usize;
    let x1 = (x0 + 1).min(w - 1);
    let y1 = (y0 + 1).min(h - 1);
    let fx = cx - x0 as f32;
    let fy = cy - y0 as f32;
    bilerp_pre(img, y0 * w, y1 * w, x0, x1, fx, fy)
}

#[inline]
fn sample_u8(img: &[u8], w: usize, h: usize, x: f32, y: f32) -> f32 {
    let cx = x.clamp(0., (w - 1) as f32);
    let cy = y.clamp(0., (h - 1) as f32);
    let x0 = cx as usize;
    let y0 = cy as usize;
    let x1 = (x0 + 1).min(w - 1);
    let y1 = (y0 + 1).min(h - 1);
    let fx = cx - x0 as f32;
    let fy = cy - y0 as f32;
    let r0 = y0 * w;
    let r1 = y1 * w;
    let a0 = img[r0 + x0] as f32;
    let top = a0 + fx * (img[r0 + x1] as f32 - a0);
    let b0 = img[r1 + x0] as f32;
    let bot = b0 + fx * (img[r1 + x1] as f32 - b0);
    top + fy * (bot - top)
}

fn downsample_u8_into(src: &[u8], src_w: usize, src_h: usize, dst: &mut [f32], dst_w: usize, dst_h: usize) {
    let rx = src_w as f32 / dst_w as f32;
    let ry = src_h as f32 / dst_h as f32;
    for y in 0..dst_h {
        let sy = ((y as f32 + 0.5) * ry - 0.5).clamp(0., (src_h - 1) as f32);
        let row = y * dst_w;
        for x in 0..dst_w {
            let sx = ((x as f32 + 0.5) * rx - 0.5).clamp(0., (src_w - 1) as f32);
            dst[row + x] = sample_u8(src, src_w, src_h, sx, sy);
        }
    }
}

fn downsample_half_into(src: &[f32], src_w: usize, src_h: usize, dst: &mut [f32], dst_w: usize, dst_h: usize) {
    for y in 0..dst_h {
        let sy0 = (y * 2).min(src_h - 1);
        let sy1 = (sy0 + 1).min(src_h - 1);
        let r0 = sy0 * src_w;
        let r1 = sy1 * src_w;
        let out_row = y * dst_w;
        for x in 0..dst_w {
            let sx0 = (x * 2).min(src_w - 1);
            let sx1 = (sx0 + 1).min(src_w - 1);
            dst[out_row + x] = 0.25 * (src[r0 + sx0] + src[r0 + sx1] + src[r1 + sx0] + src[r1 + sx1]);
        }
    }
}

fn upsample_flow_into(
    src_u: &[f32],
    src_v: &[f32],
    src_w: usize,
    src_h: usize,
    dst_u: &mut [f32],
    dst_v: &mut [f32],
    dst_w: usize,
    dst_h: usize,
) {
    let sx_scale = src_w as f32 / dst_w as f32;
    let sy_scale = src_h as f32 / dst_h as f32;
    let mult_x = dst_w as f32 / src_w as f32;
    let mult_y = dst_h as f32 / src_h as f32;
    for y in 0..dst_h {
        let sy = ((y as f32 + 0.5) * sy_scale - 0.5).clamp(0., (src_h - 1) as f32);
        let out_row = y * dst_w;
        for x in 0..dst_w {
            let sx = ((x as f32 + 0.5) * sx_scale - 0.5).clamp(0., (src_w - 1) as f32);
            dst_u[out_row + x] = sample_f32(src_u, src_w, src_h, sx, sy) * mult_x;
            dst_v[out_row + x] = sample_f32(src_v, src_w, src_h, sx, sy) * mult_y;
        }
    }
}

/// Separable 3-tap `[1, 2, 1] / 4` Gaussian-box filter (matching PurrMo `boxSmoothInPlace`).
fn box_smooth_in_place(field: &mut [f32], tmp: &mut [f32], w: usize, h: usize) {
    if w < 3 || h < 3 {
        return;
    }
    for y in 0..h {
        let row = y * w;
        tmp[row] = field[row];
        for x in 1..w - 1 {
            let i = row + x;
            tmp[i] = 0.25 * field[i - 1] + 0.5 * field[i] + 0.25 * field[i + 1];
        }
        tmp[row + w - 1] = field[row + w - 1];
    }
    for x in 0..w {
        field[x] = tmp[x];
        field[(h - 1) * w + x] = tmp[(h - 1) * w + x];
    }
    for y in 1..h - 1 {
        let row = y * w;
        for x in 0..w {
            let i = row + x;
            field[i] = 0.25 * tmp[i - w] + 0.5 * tmp[i] + 0.25 * tmp[i + w];
        }
    }
}

fn refine_level_dis_turbo(buf: &mut LevelBuffers, patch_radius: usize, iterations: usize) {
    let w = buf.width;
    let h = buf.height;
    let prev = &buf.prev;
    let curr = &buf.curr;
    let ix = &mut buf.ix;
    let iy = &mut buf.iy;

    // 1. Central-difference gradients on prev frame.
    ix.fill(0.);
    iy.fill(0.);
    for y in 1..h.saturating_sub(1) {
        let row = y * w;
        for x in 1..w.saturating_sub(1) {
            let i = row + x;
            ix[i] = 0.5 * (prev[i + 1] - prev[i - 1]);
            iy[i] = 0.5 * (prev[i + w] - prev[i - w]);
        }
    }

    // 2. Build 2D Integral Images for Ixx, Ixy, Iyy for O(1) 4-tap structure tensor lookup.
    let is = buf.int_stride;
    let int_ixx = &mut buf.int_ixx;
    let int_ixy = &mut buf.int_ixy;
    let int_iyy = &mut buf.int_iyy;
    int_ixx[..=w].fill(0.);
    int_ixy[..=w].fill(0.);
    int_iyy[..=w].fill(0.);
    for y in 1..=h {
        let img_row = (y - 1) * w;
        let int_row = y * is;
        let prev_int_row = (y - 1) * is;
        int_ixx[int_row] = 0.;
        int_ixy[int_row] = 0.;
        int_iyy[int_row] = 0.;
        let (mut sxx, mut sxy, mut syy) = (0f64, 0f64, 0f64);
        for x in 1..=w {
            let gi = img_row + (x - 1);
            let gx = ix[gi] as f64;
            let gy = iy[gi] as f64;
            sxx += gx * gx;
            sxy += gx * gy;
            syy += gy * gy;
            int_ixx[int_row + x] = int_ixx[prev_int_row + x] + sxx;
            int_ixy[int_row + x] = int_ixy[prev_int_row + x] + sxy;
            int_iyy[int_row + x] = int_iyy[prev_int_row + x] + syy;
        }
    }

    let grid_w = buf.patch_grid_w;
    let grid_h = buf.patch_grid_h;
    if grid_w == 0 || grid_h == 0 {
        return;
    }

    let patch_xs = &buf.patch_xs;
    let patch_ys = &buf.patch_ys;
    let max_local_delta = (w.max(h) as f32 * 0.22).max(12.0);
    let reg_lambda = 40.0f64;
    let max_sx = (w - 1) as f32;
    let max_sy = (h - 1) as f32;
    let use_parallel = grid_h >= 8 && w * h >= 2_500;

    // 3. Inverse-Compositional Lucas-Kanade patch solver (parallelized across patch rows).
    {
        let flow_u = &buf.flow_u;
        let flow_v = &buf.flow_v;
        let solve_row = |(gy, (out_u, out_v)): (usize, (&mut [f32], &mut [f32]))| {
            let py = patch_ys[gy];
            let y0 = py - patch_radius;
            let y1 = py + patch_radius + 1;
            let ir0 = y0 * is;
            let ir1 = y1 * is;
            for gx in 0..grid_w {
                let px = patch_xs[gx];
                let center_idx = py * w + px;
                let u0 = flow_u[center_idx];
                let v0 = flow_v[center_idx];
                let mut u = u0;
                let mut v = v0;

                let x0 = px - patch_radius;
                let x1 = px + patch_radius + 1;
                let i00 = ir0 + x0;
                let i01 = ir0 + x1;
                let i10 = ir1 + x0;
                let i11 = ir1 + x1;

                let sxx = reg_lambda + (int_ixx[i11] - int_ixx[i01] - int_ixx[i10] + int_ixx[i00]);
                let sxy = int_ixy[i11] - int_ixy[i01] - int_ixy[i10] + int_ixy[i00];
                let syy = reg_lambda + (int_iyy[i11] - int_iyy[i01] - int_iyy[i10] + int_iyy[i00]);

                let det = sxx * syy - sxy * sxy;
                if det > 1e-3 {
                    let inv_det = 1.0 / det;
                    let h00 = (syy * inv_det) as f32;
                    let h01 = (-sxy * inv_det) as f32;
                    let h11 = (sxx * inv_det) as f32;
                    let mut init_sad = 0f32;
                    let mut best_u = u0;
                    let mut best_v = v0;
                    let mut best_sad = f32::MAX;

                    for iter in 0..iterations {
                        let (mut bx, mut by, mut sad) = (0f32, 0f32, 0f32);
                        for dy in -(patch_radius as isize)..=(patch_radius as isize) {
                            let sy = (py as isize + dy) as usize;
                            let row = sy * w;
                            let wy = (sy as f32 + v).clamp(0., max_sy);
                            let wy0 = wy as usize;
                            let wy1 = (wy0 + 1).min(h - 1);
                            let fy = wy - wy0 as f32;
                            let r0 = wy0 * w;
                            let r1 = wy1 * w;

                            for dx in -(patch_radius as isize)..=(patch_radius as isize) {
                                let sx = (px as isize + dx) as usize;
                                let idx = row + sx;
                                let wx = (sx as f32 + u).clamp(0., max_sx);
                                let wx0 = wx as usize;
                                let wx1 = (wx0 + 1).min(w - 1);
                                let fx = wx - wx0 as f32;

                                let p0 = curr[r0 + wx0];
                                let top = p0 + fx * (curr[r0 + wx1] - p0);
                                let p1 = curr[r1 + wx0];
                                let bot = p1 + fx * (curr[r1 + wx1] - p1);
                                let c_val = top + fy * (bot - top);

                                let diff = prev[idx] - c_val;
                                sad += diff.abs();
                                bx += ix[idx] * diff;
                                by += iy[idx] * diff;
                            }
                        }
                        if iter == 0 {
                            init_sad = sad;
                        }
                        if sad < best_sad {
                            best_sad = sad;
                            best_u = u;
                            best_v = v;
                        }
                        let du = (h00 * bx + h01 * by).clamp(-4.0, 4.0);
                        let dv = (h01 * bx + h11 * by).clamp(-4.0, 4.0);
                        u = (u + du).clamp(-max_local_delta, max_local_delta);
                        v = (v + dv).clamp(-max_local_delta, max_local_delta);
                        if du.abs() < 0.05 && dv.abs() < 0.05 {
                            break;
                        }
                    }
                    // Verify final stepped vector too, never accept a worse aliased step.
                    if u != best_u || v != best_v {
                        let mut final_sad = 0f32;
                        for dy in -(patch_radius as isize)..=(patch_radius as isize) {
                            let sy = (py as isize + dy) as usize;
                            let row = sy * w;
                            let wy = (sy as f32 + v).clamp(0., max_sy);
                            let wy0 = wy as usize;
                            let wy1 = (wy0 + 1).min(h - 1);
                            let fy = wy - wy0 as f32;
                            let r0 = wy0 * w;
                            let r1 = wy1 * w;
                            for dx in -(patch_radius as isize)..=(patch_radius as isize) {
                                let sx = (px as isize + dx) as usize;
                                let wx = (sx as f32 + u).clamp(0., max_sx);
                                let wx0 = wx as usize;
                                let wx1 = (wx0 + 1).min(w - 1);
                                let fx = wx - wx0 as f32;
                                let p0 = curr[r0 + wx0];
                                let top = p0 + fx * (curr[r0 + wx1] - p0);
                                let p1 = curr[r1 + wx0];
                                let bot = p1 + fx * (curr[r1 + wx1] - p1);
                                final_sad += (prev[row + sx] - (top + fy * (bot - top))).abs();
                            }
                        }
                        if final_sad <= best_sad {
                            best_sad = final_sad;
                            best_u = u;
                            best_v = v;
                        }
                    }
                    if best_sad <= init_sad {
                        u = best_u;
                        v = best_v;
                    } else {
                        u = u0;
                        v = v0;
                    }
                }
                out_u[gx] = u;
                out_v[gx] = v;
            }
        };
        if use_parallel {
            buf.patch_flow_u[..grid_w * grid_h]
                .par_chunks_mut(grid_w)
                .zip(buf.patch_flow_v[..grid_w * grid_h].par_chunks_mut(grid_w))
                .enumerate()
                .for_each(solve_row);
        } else {
            buf.patch_flow_u[..grid_w * grid_h]
                .chunks_mut(grid_w)
                .zip(buf.patch_flow_v[..grid_w * grid_h].chunks_mut(grid_w))
                .enumerate()
                .for_each(solve_row);
        }
    }

    // 4. Densification: accumulate overlapping patch velocities weighted by inverse photometric error.
    // Partitioned by output Y-rows so Rayon bands never write to the same pixel index.
    buf.accum_u.fill(0.);
    buf.accum_v.fill(0.);
    buf.accum_w.fill(0.);
    let patch_out_u = &buf.patch_flow_u;
    let patch_out_v = &buf.patch_flow_v;
    let band_rows = if use_parallel {
        (h + 5) / 6
    } else {
        h
    }
    .max(1);
    let band_len = band_rows * w;

    buf.accum_u
        .par_chunks_mut(band_len)
        .zip(buf.accum_v.par_chunks_mut(band_len))
        .zip(buf.accum_w.par_chunks_mut(band_len))
        .zip(buf.flow_u.par_chunks_mut(band_len))
        .zip(buf.flow_v.par_chunks_mut(band_len))
        .enumerate()
        .for_each(|(bi, ((((au, av), aw), fu), fv))| {
            let y_min = bi * band_rows;
            let local_h = aw.len() / w;
            let y_max = (y_min + local_h).min(h);
            for gy in 0..grid_h {
                let py = patch_ys[gy];
                let sy_start = y_min.max(py - patch_radius);
                let sy_end = (y_max - 1).min(py + patch_radius);
                if sy_start > sy_end {
                    continue;
                }
                let p_row = gy * grid_w;
                for gx in 0..grid_w {
                    let px = patch_xs[gx];
                    let p_idx = p_row + gx;
                    let u = patch_out_u[p_idx];
                    let v = patch_out_v[p_idx];
                    let sx_start = px - patch_radius;
                    let sx_end = px + patch_radius;

                    for sy in sy_start..=sy_end {
                        let g_row = sy * w;
                        let l_row = (sy - y_min) * w;
                        let wy = (sy as f32 + v).clamp(0., max_sy);
                        let wy0 = wy as usize;
                        let wy1 = (wy0 + 1).min(h - 1);
                        let fy = wy - wy0 as f32;
                        let r0 = wy0 * w;
                        let r1 = wy1 * w;

                        for sx in sx_start..=sx_end {
                            let gi = g_row + sx;
                            let li = l_row + sx;
                            let wx = (sx as f32 + u).clamp(0., max_sx);
                            let wx0 = wx as usize;
                            let wx1 = (wx0 + 1).min(w - 1);
                            let fx = wx - wx0 as f32;

                            let p0 = curr[r0 + wx0];
                            let top = p0 + fx * (curr[r0 + wx1] - p0);
                            let p1 = curr[r1 + wx0];
                            let bot = p1 + fx * (curr[r1 + wx1] - p1);
                            let c_val = top + fy * (bot - top);

                            let err = (prev[gi] - c_val).abs();
                            let wt = 1.0 / (1.0 + err * 0.15);
                            au[li] += u * wt;
                            av[li] += v * wt;
                            aw[li] += wt;
                        }
                    }
                }
            }
            for i in 0..aw.len() {
                let ws = aw[i];
                if ws > 1e-4 {
                    fu[i] = au[i] / ws;
                    fv[i] = av[i] / ws;
                }
            }
        });
}
