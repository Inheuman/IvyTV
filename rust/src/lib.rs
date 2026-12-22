//! Ivy TV's playlist reader. Kotlin calls `M3u.nativeParse`, which is the only JNI entry point.

mod m3u;

use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JClass};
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
