// JNI handles are private to one render worker and released in its finally block.
use super::*;
use jni::{
    objects::{JByteBuffer, JClass},
    JNIEnv,
};

#[cfg(target_os = "android")]
extern "C" {
    fn setpriority(which: i32, who: u32, prio: i32) -> i32;
}

#[no_mangle]
pub extern "system" fn Java_app_mochimo_Render_create(
    _: JNIEnv,
    _: JClass,
    w: i32,
    h: i32,
    fps: i32,
    slow: i32,
    mode: i32,
    t: f32,
) -> i64 {
    let _ = rayon::ThreadPoolBuilder::new()
        .num_threads(
            std::thread::available_parallelism()
                .map_or(2, |n| n.get().saturating_sub(1).clamp(2, 4)),
        )
        .start_handler(|_| {
            #[cfg(target_os = "android")]
            unsafe {
                // Ask Android's scheduler for higher CPU priority (-4) so minimized
                // foreground-service renders don't get stuck on LITTLE efficiency cores.
                let _ = setpriority(0, 0, -4);
            }
        })
        .build_global();
    Box::into_raw(Box::new(Engine::new(
        w as _, h as _, fps as _, slow as _, mode, t,
    ))) as usize as i64
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_dropEngine(_: JNIEnv, _: JClass, id: i64) {
    drop(Box::from_raw(id as usize as *mut Engine))
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_submit(
    _: JNIEnv,
    _: JClass,
    id: i64,
    pts: i64,
    eos: u8,
) -> i32 {
    let e = &mut *(id as usize as *mut Engine);
    e.push(pts, eos != 0);
    e.duplicates
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_next(_: JNIEnv, _: JClass, id: i64) -> i64 {
    (&mut *(id as usize as *mut Engine)).next()
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_copyPlane(
    env: JNIEnv,
    _: JClass,
    id: i64,
    p: i32,
    buf: JByteBuffer,
    row: i32,
    pixel: i32,
    write: u8,
) -> u8 {
    let e = &mut *(id as usize as *mut Engine);
    if !(0..3).contains(&p) || row <= 0 || pixel <= 0 {
        return 0;
    }
    let (off, w, h) = e.plane(p as usize);
    let (r, s) = (row as usize, pixel as usize);
    let (Ok(ptr), Ok(len)) = (
        env.get_direct_buffer_address(&buf),
        env.get_direct_buffer_capacity(&buf),
    ) else {
        return 0;
    };
    if r > len
        || s > 8
        || r < (w - 1) * s + 1
        || len / r < h - 1
        || len - (h - 1) * r < (w - 1) * s + 1
    {
        return 0;
    }
    for y in 0..h {
        let dst = ptr.add(y * r);
        let i = off + y * w;
        if write != 0 {
            if s == 1 {
                std::ptr::copy_nonoverlapping(e.out.as_ptr().add(i), dst, w)
            } else {
                for x in 0..w {
                    *dst.add(x * s) = e.out[i + x]
                }
            }
        } else if s == 1 {
            std::ptr::copy_nonoverlapping(dst, e.b.as_mut_ptr().add(i), w)
        } else {
            for x in 0..w {
                e.b[i + x] = *dst.add(x * s)
            }
        }
    }
    1
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_setRepairLimit(
    _: JNIEnv,
    _: JClass,
    id: i64,
    ms: i32,
) {
    (&mut *(id as usize as *mut Engine)).repair_limit = ms.clamp(100, 1000) as i64 * 1000;
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_scanMode(_: JNIEnv, _: JClass, id: i64) {
    (&mut *(id as usize as *mut Engine)).scan_only = true;
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_cutCount(
    _: JNIEnv,
    _: JClass,
    id: i64,
) -> i32 {
    (&mut *(id as usize as *mut Engine)).cuts
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_setAutoClean(
    _: JNIEnv,
    _: JClass,
    id: i64,
    thresh: f32,
) {
    (&mut *(id as usize as *mut Engine)).set_auto_clean(thresh);
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_flushClean(
    _: JNIEnv,
    _: JClass,
    id: i64,
) -> i64 {
    (&mut *(id as usize as *mut Engine)).flush_clean()
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_cleanDropped(
    _: JNIEnv,
    _: JClass,
    id: i64,
) -> i32 {
    (&mut *(id as usize as *mut Engine)).clean_dropped
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_mochimo_Render_setJellyMode(
    _: JNIEnv,
    _: JClass,
    id: i64,
    level: i32,
) {
    (&mut *(id as usize as *mut Engine)).set_jelly_mode(level);
}
