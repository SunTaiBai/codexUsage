"""Check an APK and its checksum against the corresponding archived ARM64 runtime."""
from pathlib import Path
import argparse, hashlib, json, re, zipfile
root=Path(__file__).resolve().parent.parent
pin=json.loads((root/'prebuilt/runtime.json').read_text(encoding='utf8'))
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('apk', nargs='?', type=Path, help='Signed APK (defaults to the latest published update)')
apk=parser.parse_args().apk
if apk is None:
    def version(path):
        return tuple(map(int,re.findall(r'\d+',path.name.split('-arm64')[0])))
    apk=max((root/'dist').glob('PocketQuota-*-arm64.apk'),key=version,default=None)
    if not apk:parser.error('No signed APK in dist. Run scripts/build-release.ps1 first.')
lib=pin['library']
def require(value, message):
    if not value:raise ValueError(message)
def sha256(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f,'sha256').hexdigest()
digest=sha256(apk)
require(digest==apk.with_suffix('.apk.sha256').read_text(encoding='ascii').split()[0],'APK SHA-256 mismatch')
if apk.name==pin['originalApk']:
    require(digest==pin['originalApkSha256'],'The original signed APK changed')
    pin=json.loads((root/'prebuilt/runtime-0.1.0.json').read_text(encoding='utf8'))
require(sha256(root/'prebuilt'/pin['directory']/lib)==pin['sha256'],'Prebuilt library checksum mismatch')
with zipfile.ZipFile(apk) as z:
    require(z.testzip() is None,'Corrupt zip')
    paths=z.namelist()
    require([p for p in paths if p.startswith('lib/') and p.endswith('.so')]==['lib/'+lib],'Unexpected ABI or library')
    so=z.read('lib/'+lib)
    require(b'PocketBoot' not in so and b'usage-ring:codex-in-process:rust-v0.148.0' in so,'Wrong build of native runtime')
    require(so[:6]==b'\x7fELF\x02\x01' and int.from_bytes(so[18:20],'little')==183,'Expected ARM64 ELF')
    require(hashlib.sha256(so).hexdigest()==pin['sha256'],'Native library differs from the pinned release')
    if apk.name!=pin['originalApk']:
        for method in ('readRateLimits','readUsage','readModels','beginDeviceLogin','pollLogin','logout','start','shutdown'):
            require(('Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_'+method).encode() in so, 'Missing JNI method '+method)
        for license_path in ['ionicons/LICENSE','nunito/LICENSE.txt']:
            require('assets/notices/'+license_path in paths,'Missing license '+license_path)
    require('assets/notices/UsageRing-NOTICE' in paths,'Missing notices')
    dex=b''.join(z.read(p) for p in paths if re.fullmatch(r'classes\d*\.dex',p))
    for cls in ('io/github/yunhyok/usagering/data/NativeCodexBridgeNative','org/rustls/platformverifier/CertificateVerifier',
                'cn/usage/pocket/QuotaWidget','cn/usage/pocket/MiniWidget','cn/usage/pocket/LoginService','cn/usage/pocket/QuotaWorker'):
        require(('L'+cls+';').encode() in dex, 'Missing class '+cls)
    if apk.name!=pin['originalApk']:
        for cls in ('StripWidget','LargeWidget','WidgetPinned','WidgetPainter','ActivityStats','WidgetSpec'):
            require(('Lcn/usage/pocket/'+cls+';').encode() in dex,'Missing class '+cls)
    print('APK verified. ARM64 library, DEX classes, notices and SHA-256 OK.')
    print(apk.name,apk.stat().st_size,digest)
