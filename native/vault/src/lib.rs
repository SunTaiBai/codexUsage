//! The process key is unwrapped by Android Keystore before starting the account client.
//! No credential is exported to Java. The on-disk format is header || nonce || ciphertext+tag.
use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM};
use ring::rand::{SecureRandom, SystemRandom};
use std::io::{Error, Result};
use std::sync::Mutex;
use zeroize::Zeroizing;

const HEADER: &[u8; 4] = b"PQ01";
static KEY: Mutex<Option<Zeroizing<[u8; 32]>>> = Mutex::new(None);
fn invalid() -> Error { Error::other("credential vault unavailable") }

pub fn set(key: &[u8]) -> Result<()> {
    let value: [u8;32] = key.try_into().map_err(|_| invalid())?;
    *KEY.lock().map_err(|_| invalid())? = Some(Zeroizing::new(value));
    Ok(())
}
pub fn clear() {
    if let Ok(mut guard) = KEY.lock() { *guard = None; }
}
fn cipher() -> Result<LessSafeKey> {
    let guard = KEY.lock().map_err(|_| invalid())?;
    let key = guard.as_ref().ok_or_else(invalid)?;
    Ok(LessSafeKey::new(UnboundKey::new(&AES_256_GCM, &key[..]).map_err(|_| invalid())?))
}
pub fn seal(plain: &[u8]) -> Result<Vec<u8>> {
    let mut iv = [0u8;12];
    SystemRandom::new().fill(&mut iv).map_err(|_| invalid())?;
    let mut bytes = plain.to_vec();
    cipher()?.seal_in_place_append_tag(Nonce::assume_unique_for_key(iv), Aad::from(HEADER), &mut bytes).map_err(|_|invalid())?;
    let mut out = HEADER.to_vec();
    out.extend_from_slice(&iv);
    out.append(&mut bytes);
    Ok(out)
}
pub fn open(bytes: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    if !bytes.starts_with(HEADER) || bytes.len()<32 { return Err(invalid()); }
    let iv=Nonce::try_assume_unique_for_key(&bytes[4..16]).map_err(|_|invalid())?;
    let mut plain=Zeroizing::new(bytes[16..].to_vec());
    let size=cipher()?.open_in_place(iv,Aad::from(HEADER), &mut plain).map_err(|_|invalid())?.len();
    plain.truncate(size);
    Ok(plain)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn persistence_and_key_loss() {
        let msg=b"sample-only";
        assert!(seal(msg).is_err());
        set(&[2;32]).unwrap();
        let mut blob=seal(msg).unwrap();
        assert_ne!(blob,seal(msg).unwrap());
        assert!(!blob.windows(msg.len()).any(|p| p==msg));
        clear();
        assert!(open(&blob).is_err());
        set(&[3;32]).unwrap();
        assert!(open(&blob).is_err());
        set(&[2;32]).unwrap();
        assert_eq!(open(&blob).unwrap().as_slice(),msg);
        blob[18]^=1;
        assert!(open(&blob).is_err());
        assert!(open(msg).is_err());
        clear();
    }
}
