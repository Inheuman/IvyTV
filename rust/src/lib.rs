//! Ivy TV's native code: the playlist reader, the equalizer and limiter, search and grouping.

mod eq;
mod groups;
mod limiter;
mod m3u;
mod search;

use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use eq::{BANDS, Equalizer};
use jni::objects::{JByteArray, JByteBuffer, JClass, JFloatArray, JIntArray};
use limiter::{Limiter, METERS};
use std::collections::HashMap;
use std::fs::File;
use std::io::BufReader;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, LazyLock, Mutex};

/// What one audio processor owns.
struct Chain {
    eq: Equalizer,
    limiter: Limiter,
}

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
    let (rate, channels) = (rate.max(0) as u32, channels.max(0) as usize);
    let chain = Chain { eq: Equalizer::new(rate, channels), limiter: Limiter::new(rate, channels) };
    Box::into_raw(Box::new(chain)) as i64
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeLimiter_destroy<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: i64,
) {
    if handle != 0 {
        // SAFETY: the handle came from `create`, and Kotlin zeroes it after this call.
        drop(unsafe { Box::from_raw(handle as *mut Chain) });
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
            let chain = &mut *(handle as *mut Chain);
            let samples = std::slice::from_raw_parts_mut(data.cast::<i16>(), bytes.max(0) as usize / 2);
            chain.eq.process(samples);
            chain.limiter.process(samples, enabled, gain_db, &mut *out.cast::<[f32; METERS]>());
        }
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeLimiter_setGains<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: i64,
    gains: JFloatArray<'local>,
) {
    env.with_env(|env| -> jni::errors::Result<()> {
        let mut values = [0.0f32; BANDS];
        gains.get_region(env, 0, &mut values)?;
        if handle != 0 {
            // SAFETY: the handle came from `create` and is only used on the audio thread.
            unsafe { &mut *(handle as *mut Chain) }.eq.set_gains(&values);
        }
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

// Search indexes are looked up by number, so a search still running can never touch freed memory.
static INDEXES: LazyLock<Mutex<HashMap<i64, Arc<search::Index>>>> = LazyLock::new(Default::default);
static NEXT_INDEX: AtomicI64 = AtomicI64::new(1);

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeSearch_create<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    packed: JByteArray<'local>,
) -> i64 {
    env.with_env(|env| -> jni::errors::Result<i64> {
        let index = Arc::new(search::Index::new(&env.convert_byte_array(&packed)?));
        let id = NEXT_INDEX.fetch_add(1, Ordering::Relaxed);
        INDEXES.lock().unwrap_or_else(|e| e.into_inner()).insert(id, index);
        Ok(id)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeSearch_destroy<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
) {
    INDEXES.lock().unwrap_or_else(|e| e.into_inner()).remove(&id);
}

fn int_array<'local>(env: &mut jni::Env<'local>, values: &[i32]) -> jni::errors::Result<JIntArray<'local>> {
    let array = JIntArray::new(env, values.len())?;
    array.set_region(env, 0, values)?;
    Ok(array)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeSearch_search<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
    query: JByteArray<'local>,
    limit: i32,
) -> JIntArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JIntArray<'local>> {
        let query = env.convert_byte_array(&query)?;
        let index = INDEXES.lock().unwrap_or_else(|e| e.into_inner()).get(&id).cloned();
        let found = index
            .map(|i| i.search(&String::from_utf8_lossy(&query), limit.max(0) as usize))
            .unwrap_or_default();
        int_array(env, &found)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeGroups_index<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    packed: JByteArray<'local>,
) -> JIntArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JIntArray<'local>> {
        let found = groups::index(&env.convert_byte_array(&packed)?);
        int_array(env, &found)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}
