//! A real authenticated desktop channel for subprocess contract tests. No production bypass.
#![allow(dead_code)]
use hmac::{Hmac, KeyInit, Mac};
use rand::TryRng;
use sha2::Sha256;
use std::{io::{Read,Write},net::{TcpListener,TcpStream},path::PathBuf,sync::{Arc,OnceLock,atomic::{AtomicBool,Ordering}},time::Duration};
use serde_json::json;

pub struct Owner { pub path: PathBuf, live: Arc<AtomicBool>, _directory: tempfile::TempDir }
impl Owner {
    pub fn start() -> Self {
        let directory=tempfile::tempdir().unwrap();
        let listener=TcpListener::bind("127.0.0.1:0").unwrap(); listener.set_nonblocking(true).unwrap();
        let mut key=[0;32]; rand::rngs::SysRng.try_fill_bytes(&mut key).unwrap();
        let descriptor=serde_json::to_vec(&json!({"version":1,"port":listener.local_addr().unwrap().port(),"key":hex::encode(key)})).unwrap();
        let path=directory.path().join("owner-session");
        std::fs::write(&path,protect(descriptor)).unwrap();
        #[cfg(unix)] { use std::os::unix::fs::PermissionsExt; std::fs::set_permissions(&path,std::fs::Permissions::from_mode(0o600)).unwrap(); }
        let live=Arc::new(AtomicBool::new(true)); let active=live.clone();
        std::thread::spawn(move || {
            while active.load(Ordering::Acquire) {
                match listener.accept() {
                    Ok((socket,_)) => { let a=active.clone(); std::thread::spawn(move || { let _=serve(socket,&key,&a); }); },
                    Err(e) if e.kind()==std::io::ErrorKind::WouldBlock => std::thread::sleep(Duration::from_millis(2)),
                    Err(_) => break,
                }
            }
        });
        Self { path,live,_directory:directory }
    }
    pub fn stop(&self) { self.live.store(false,Ordering::Release); }
}
impl Drop for Owner { fn drop(&mut self) { self.stop(); } }
pub fn owner() -> &'static std::path::Path { static OWNER: OnceLock<Owner> = OnceLock::new(); &OWNER.get_or_init(Owner::start).path }

fn sign(key: &[u8], label: &[u8], n: &[u8], body: &[u8]) -> Hmac<Sha256> {
    let mut m=Hmac::<Sha256>::new_from_slice(key).unwrap(); m.update(label);m.update(n);m.update(body);m
}
fn serve(mut s: TcpStream,key: &[u8],live: &AtomicBool) -> std::io::Result<()> {
    // Windows inherits FIONBIO from the listener for accepted sockets.
    s.set_nonblocking(false)?;
    s.set_read_timeout(Some(Duration::from_secs(2)))?;s.set_write_timeout(Some(Duration::from_secs(2)))?;
    let mut n=[0;64];s.read_exact(&mut n[..32])?;rand::rngs::SysRng.try_fill_bytes(&mut n[32..]).unwrap();
    s.write_all(&n[32..])?;s.write_all(&sign(key,b"server",&n,&[]).finalize().into_bytes())?;
    let mut len=[0;4];s.read_exact(&mut len)?;let len=u32::from_be_bytes(len) as usize;if len>4096{return Ok(());}
    let mut body=vec![0;len];s.read_exact(&mut body)?;let mut proof=[0;32];s.read_exact(&mut proof)?;
    if sign(key,b"request",&n,&body).verify_slice(&proof).is_err() || !live.load(Ordering::Acquire) {return Ok(());}
    if serde_json::from_slice::<serde_json::Value>(&body).unwrap()!=json!({"op":"owner"}) {return Ok(());}
    let reply=br#"{"ok":true,"data":{"unlocked":true}}"#;
    s.write_all(&(reply.len() as u32).to_be_bytes())?;s.write_all(reply)?;s.write_all(&sign(key,b"reply",&n,reply).finalize().into_bytes())?;Ok(())
}
#[cfg(not(windows))] fn protect(bytes: Vec<u8>) -> Vec<u8> { bytes }
#[cfg(windows)] fn protect(mut bytes: Vec<u8>) -> Vec<u8> {
    use windows_sys::Win32::{Security::Cryptography::{CryptProtectData,CRYPT_INTEGER_BLOB,CRYPTPROTECT_UI_FORBIDDEN},Foundation::LocalFree};
    let input=CRYPT_INTEGER_BLOB { cbData:bytes.len() as u32,pbData:bytes.as_mut_ptr() };
    let mut output=CRYPT_INTEGER_BLOB { cbData:0,pbData:std::ptr::null_mut() };
    unsafe {
        assert_ne!(CryptProtectData(&input,std::ptr::null(),std::ptr::null(),std::ptr::null(),std::ptr::null(),CRYPTPROTECT_UI_FORBIDDEN,&mut output),0);
        let protected=std::slice::from_raw_parts(output.pbData,output.cbData as usize).to_vec();
        LocalFree(output.pbData.cast()); bytes.fill(0); protected
    }
}
