//! Ivy TV's native code: the playlist reader and the audio limiter.

mod limiter;
mod m3u;

use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JByteBuffer, JClass};
use limiter::{Limiter, METERS};
use std::fs::File;
use std::io::BufReader;

/// Takes the file path as UTF-8 bytes. Returns name, url, group and logo of every channel,
/// each followed by a zero byte, or null if the file could not be read.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_M3u_nativeParse<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JByteArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JByteArray<'local>> {
        let path = String::from_utf8_lossy(&env.convert_byte_array(&path)?).into_owned();
        match File::open(path).and_then(|file| m3u::parse(BufReader::new(file))) {
            Ok(packed) => env.byte_array_from_slice(&packed),
            Err(_) => Ok(JByteArray::default()),
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeLimiter_create<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    rate: i32,
    channels: i32,
) -> i64 {
    let limiter = Limiter::new(rate.max(0) as u32, channels.max(0) as usize);
    Box::into_raw(Box::new(limiter)) as i64
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeLimiter_destroy<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: i64,
) {
    if handle != 0 {
        // SAFETY: the handle came from `create`, and Kotlin zeroes it after this call.
        drop(unsafe { Box::from_raw(handle as *mut Limiter) });
    }
}

/// `pcm` is a direct buffer of native-order 16-bit samples; `meters` a direct buffer of floats.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeLimiter_process<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: i64,
    pcm: JByteBuffer<'local>,
    bytes: i32,
    enabled: bool,
    gain_db: f32,
    meters: JByteBuffer<'local>,
) {
    env.with_env(|env| -> jni::errors::Result<()> {
        let data = env.get_direct_buffer_address(&pcm)?;
        let out = env.get_direct_buffer_address(&meters)?;
        let fits = env.get_direct_buffer_capacity(&pcm)? >= bytes.max(0) as usize
            && env.get_direct_buffer_capacity(&meters)? >= METERS * 4;
        if handle == 0 || !fits || data as usize % 2 != 0 || out as usize % 4 != 0 {
            return Ok(());
        }
        // SAFETY: sizes and alignment were checked above, and the handle is only used on the audio thread.
        unsafe {
            let limiter = &mut *(handle as *mut Limiter);
            let samples = std::slice::from_raw_parts_mut(data.cast::<i16>(), bytes.max(0) as usize / 2);
            limiter.process(samples, enabled, gain_db, &mut *out.cast::<[f32; METERS]>());
        }
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}
