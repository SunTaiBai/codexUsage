"""On GNU Windows use equivalent Fluent runtime lookups instead of the crashing host fl! proc-macro."""
from pathlib import Path
import shutil, tarfile, urllib.request, tomllib, hashlib
root=Path(__file__).resolve().parent.parent
base=root/'.local'
stage=base/'age'
source=base/'vendor'/'age-0.11.5'
if not (source/'Cargo.toml').exists():
    pin=next(p for p in tomllib.loads((root/'native/Cargo.lock').read_text(encoding='utf8'))['package'] if p['name']=='age')
    assert pin['version']=='0.11.5'
    archive=base/'age-0.11.5.crate'
    urllib.request.urlretrieve('https://static.crates.io/crates/age/age-0.11.5.crate',archive)
    if hashlib.sha256(archive.read_bytes()).hexdigest()!=pin['checksum']:raise ValueError('age checksum mismatch')
    with tarfile.open(archive,'r:gz') as tf:tf.extractall(base/'vendor',filter='data')
shutil.copytree(source,stage,dirs_exist_ok=True)
p=stage/'src'/'i18n.rs'
s=p.read_text(encoding='utf8')
s=s.replace('i18n_embed_fl::fl!($crate::i18n::LANGUAGE_LOADER, $message_id, $($args), *)','''{
            let mut args = std::collections::HashMap::new();
            $(args.insert(stringify!($key), ($value).into());)*
            $crate::i18n::LANGUAGE_LOADER.get_args_concrete($message_id, args)
        }''')
s=s.replace('i18n_embed_fl::fl!($crate::i18n::LANGUAGE_LOADER, $message_id)','$crate::i18n::LANGUAGE_LOADER.get($message_id)')
s=s.replace('$($args:expr),*','$($key:ident = $value:expr),*').replace('$($args), *','$($key = $value), *')
assert 'i18n_embed_fl' not in s
p.write_text(s,encoding='utf8')
f=base/'native'/'Cargo.toml'
text=f.read_text(encoding='utf8')
if 'age = { path' not in text:
    f.write_text(text.replace('[patch.crates-io]','[patch.crates-io]\nage = { path = "../age" }'),encoding='utf8')
