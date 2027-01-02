//! Ivy TV's native code: the playlist table, the equalizer and limiter, search, and the logo
//! margin-trim scan.

mod eq;
mod groups;
mod limiter;
mod m3u;
mod search;
mod table;
mod trim;

use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use eq::{BANDS, Equalizer};
use jni::objects::{JByteArray, JByteBuffer, JClass, JFloatArray, JIntArray, JObject, JObjectArray, JString};
use limiter::{Limiter, METERS};
use table::Table;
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

// Tables are looked up by number, so a call that arrives after Kotlin released one finds nothing
// instead of freed memory.
static TABLES: LazyLock<Mutex<HashMap<i64, Arc<Table>>>> = LazyLock::new(Default::default);
static NEXT_TABLE: AtomicI64 = AtomicI64::new(1);

fn register(table: Table) -> i64 {
    let id = NEXT_TABLE.fetch_add(1, Ordering::Relaxed);
    TABLES.lock().unwrap_or_else(|e| e.into_inner()).insert(id, Arc::new(table));
    id
}

/// Runs [f] on the table with this number, or returns [missing] when it has been released.
fn with_table<T>(id: i64, missing: T, f: impl FnOnce(&Table) -> T) -> T {
    let table = TABLES.lock().unwrap_or_else(|e| e.into_inner()).get(&id).cloned();
    table.map(|table| f(&table)).unwrap_or(missing)
}

/// Like [with_table], but the table may be borrowed only inside [f] — for work that reads its
/// packed bytes directly (a channel row) instead of copying them out first. The map lock is
/// released before [f] runs, so callers never serialize on each other.
fn with_table_ref<R>(id: i64, f: impl for<'a> FnOnce(Option<&'a Table>) -> R) -> R {
    let table = TABLES.lock().unwrap_or_else(|e| e.into_inner()).get(&id).cloned();
    f(table.as_deref())
}

fn utf8(bytes: &[u8]) -> String {
    String::from_utf8_lossy(bytes).into_owned()
}

fn string_array<'local>(env: &mut jni::Env<'local>, values: &[String]) -> jni::errors::Result<JObjectArray<'local>> {
    let class = env.find_class(jni::jni_str!("java/lang/String"))?;
    let array = env.new_object_array(values.len() as i32, class, JObject::null())?;
    for (i, value) in values.iter().enumerate() {
        let string = env.new_string(value)?;
        array.set_element(env, i, string)?;
    }
    Ok(array)
}

/// Takes the file path as UTF-8 bytes. Returns the number of a new table with the playlist's channels
/// (name, url, group and logo of each), or 0 if the file could not be read.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_parse<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JByteArray<'local>,
) -> i64 {
    env.with_env(|env| -> jni::errors::Result<i64> {
        let path = String::from_utf8_lossy(&env.convert_byte_array(&path)?).into_owned();
        let table = File::open(path).and_then(|file| {
            let mut packed = Vec::new();
            m3u::parse_into(BufReader::new(file), &mut packed)?;
            Ok(Table::new(packed))
        });
        Ok(table.map(register).unwrap_or(0))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// The same records as a block of bytes: name\0url\0group\0logo\0 for every channel.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_fromPacked<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    packed: JByteArray<'local>,
) -> i64 {
    env.with_env(|env| -> jni::errors::Result<i64> {
        Ok(register(Table::new(env.convert_byte_array(&packed)?)))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_close<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
) {
    TABLES.lock().unwrap_or_else(|e| e.into_inner()).remove(&id);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_size<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
) -> i32 {
    with_table(id, 0, |table| table.len() as i32)
}

/// Writes the name, link, group and logo of one channel into `out` (a String[4] that Kotlin owns
/// and reuses), or nulls it when there is no such channel — which also tells Kotlin that the
/// table has been released. The strings are built straight out of the packed bytes, so a channel
/// copy allocates nothing on this side.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_row<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
    index: i32,
    out: JObjectArray<'local>,
) {
    env.with_env(|env| -> jni::errors::Result<()> {
        with_table_ref(id, |table| -> jni::errors::Result<()> {
            match table.and_then(|table| table.row(index.max(0) as usize)) {
                Some(fields) => {
                    for (i, field) in fields.iter().enumerate() {
                        let string = env.new_string(String::from_utf8_lossy(field))?;
                        out.set_element(env, i, string)?;
                    }
                }
                None => {
                    for i in 0..4 {
                        out.set_element(env, i, JObject::null())?;
                    }
                }
            }
            Ok(())
        })
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// The link of one channel, or null if there is no such channel.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_url<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
    index: i32,
) -> JString<'local> {
    env.with_env(|env| -> jni::errors::Result<JString<'local>> {
        match with_table(id, None, |table| table.url(index.max(0) as usize).map(utf8)) {
            Some(url) => env.new_string(url),
            None => Ok(JString::null()),
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// The number of the channel with this link (as UTF-8 bytes), or -1.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_indexOfUrl<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
    url: JByteArray<'local>,
) -> i32 {
    env.with_env(|env| -> jni::errors::Result<i32> {
        let url = env.convert_byte_array(&url)?;
        Ok(with_table(id, None, |table| table.index_of_url(&url)).map_or(-1, |at| at as i32))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// The channels of one group (its name as UTF-8 bytes), in playlist order.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_group<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
    group: JByteArray<'local>,
) -> JIntArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JIntArray<'local>> {
        let group = env.convert_byte_array(&group)?;
        let found: Vec<i32> = with_table(id, Vec::new(), |table| table.group(&group).into_iter().map(|at| at as i32).collect());
        int_array(env, &found)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Every group in name order.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_groupNames<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
) -> JObjectArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JObjectArray<'local>> {
        let names: Vec<String> = with_table(id, Vec::new(), |table| table.groups().iter().map(|(name, _)| name.clone()).collect());
        string_array(env, &names)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// The channels with these links (UTF-8 bytes, each followed by a zero byte), in the order given.
/// Links that are not in the playlist are skipped.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_positions<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
    urls: JByteArray<'local>,
) -> JIntArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JIntArray<'local>> {
        let urls = env.convert_byte_array(&urls)?;
        let links: Vec<&[u8]> = urls.split(|&b| b == 0).filter(|link| !link.is_empty()).collect();
        let found: Vec<i32> = with_table(id, Vec::new(), |table| table.positions(links).into_iter().map(|at| at as i32).collect());
        int_array(env, &found)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// name\0url\0group\0logo\0 of several channels in one call; empty when the table has been released.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTable_rows<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    id: i64,
    positions: JIntArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JByteArray<'local>> {
        let mut wanted = vec![0i32; positions.len(env)?];
        positions.get_region(env, 0, &mut wanted)?;
        let rows = with_table(id, Vec::new(), |table| table.packed_rows(wanted.iter().map(|&at| at.max(0) as usize)));
        env.byte_array_from_slice(&rows)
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
    gain_db: f32,
    meters: JByteBuffer<'local>,
) {
    env.with_env(|env| -> jni::errors::Result<()> {
        let data = env.get_direct_buffer_address(&pcm)?;
        let out = env.get_direct_buffer_address(&meters)?;
        let fits = env.get_direct_buffer_capacity(&pcm)? >= bytes.max(0) as usize
            && env.get_direct_buffer_capacity(&meters)? >= METERS * 4;
        // A buffer that is not 2-byte aligned for i16 samples (or 4-byte for the meters) can only
        // come from a programming error: the audio then passes through untouched rather than
        // crashing the audio thread. An odd byte count likewise leaves the final byte alone.
        if handle == 0 || !fits || data as usize % 2 != 0 || out as usize % 4 != 0 {
            return Ok(());
        }
        // SAFETY: sizes and alignment were checked above, and the handle is only used on the audio thread.
        unsafe {
            let chain = &mut *(handle as *mut Chain);
            let samples = std::slice::from_raw_parts_mut(data.cast::<i16>(), bytes.max(0) as usize / 2);
            chain.eq.process(samples);
            chain.limiter.process(samples, gain_db, &mut *out.cast::<[f32; METERS]>());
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

/// The channel table's names and groups that Kotlin has to normalise before an index can be built.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeSearch_nonAscii<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    table: i64,
) -> JByteArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JByteArray<'local>> {
        env.byte_array_from_slice(&with_table(table, Vec::new(), |t| t.non_ascii()))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Builds the index straight from the channel table.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeSearch_create<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    table: i64,
    originals: JByteArray<'local>,
    normalised: JByteArray<'local>,
) -> i64 {
    env.with_env(|env| -> jni::errors::Result<i64> {
        let originals = env.convert_byte_array(&originals)?;
        let normalised = env.convert_byte_array(&normalised)?;
        let text = with_table(table, Vec::new(), |t| t.search_text(&originals, &normalised));
        let index = Arc::new(search::Index::new(&text));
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

/// The artwork bounds in `pixels` (a direct buffer holding the RGBA bytes of one ARGB_8888 bitmap):
/// left, top, right, bottom and 1 when the background is transparent. `left` is -1 when there is
/// nothing to trim, or when the buffer does not hold width × height pixels.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_noircipher_ivytv_NativeTrim_rect<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    pixels: JByteBuffer<'local>,
    width: i32,
    height: i32,
) -> JIntArray<'local> {
    env.with_env(|env| -> jni::errors::Result<JIntArray<'local>> {
        let (w, h) = (width.max(0) as usize, height.max(0) as usize);
        let fits = env.get_direct_buffer_capacity(&pixels)? >= w * h * 4;
        let rect = if fits {
            let data = env.get_direct_buffer_address(&pixels)?;
            // SAFETY: the capacity check above covers every byte the scan reads, and the scan
            // only reads them.
            trim::scan(unsafe { std::slice::from_raw_parts(data, w * h * 4) }, w, h)
        } else {
            [-1, -1, -1, -1, 0]
        };
        int_array(env, &rect)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}
