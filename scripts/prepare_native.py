"""Stage the reviewed Android patches against pinned Codex, without altering its checkout."""
import os, sys, shutil, tomllib, re, subprocess, hashlib
from pathlib import Path
root = Path(__file__).resolve().parent.parent
base = root / '.local'
tool = base / 'tool'
out = base / 'native'
engine = base / 'engine'
up = tool / 'codex'
patch = root / 'third_party/openai-codex/patches'
rev = subprocess.check_output(['git','-C',str(up),'rev-parse','HEAD'],text=True).strip()
assert rev == '3ba0f711642a888aec92a611a3f3b2211157ff89'
def read(p):return p.read_text(encoding='utf8')
def write(p,s):
    if not p.exists() or read(p)!=s:p.write_text(s,encoding='utf8',newline='\n')
def replace(txt,old,new):
    assert txt.count(old)==1, old
    return txt.replace(old,new)
out.mkdir(parents=True,exist_ok=True)
def copy(src,dst):
    src,dst=Path(src),Path(dst)
    if not dst.exists() or src.read_bytes()!=dst.read_bytes():
        shutil.copy2(src,dst)
def stage(src,dst):
    shutil.copytree(src,dst,dirs_exist_ok=True,copy_function=copy,ignore=shutil.ignore_patterns('.git','target'))
stage(up/'codex-rs',engine)
# Some Rust modules compile in repository-relative files.
for item in ('docs','README.md','LICENSE','CHANGELOG.md','.github','codex-cli'):
    src=up/item
    if src.is_dir():stage(src,base/item)
    elif src.is_file():copy(src,base/item)
manifest=engine/'Cargo.toml'
text=read(manifest)
text=re.sub(r'^nucleo = \{ git = [^\n]+', 'nucleo = { path = "../tool/src-nucleo" }',text,flags=re.M)
write(manifest,text)
ws={}
for mf in engine.rglob('Cargo.toml'):
    config=tomllib.loads(read(mf))
    if 'package' in config:ws[config['package']['name']]=mf.parent
def local_deps(txt,at):
    def path(m):
        name=m[1]
        return f'path = "{Path(os.path.relpath(ws[name],at)).as_posix()}", package = "{name}"'
    return re.sub(r'git = "https://github.com/openai/codex.git", rev = "[a-f0-9]+", package = "([^"]+)"',path,txt)
for name,loc in [('app-server','app-server'),('codex-git-utils','git-utils')]:
    stage(patch/name, engine/loc)
    mf=engine/loc/'Cargo.toml'
    write(mf,local_deps(read(mf),mf.parent))
# Point every account read, write and refresh at the exact same sealed store.
login=engine/'login'
file=login/'Cargo.toml'
write(file,replace(read(file),'[dependencies]','[dependencies]\npocket-vault = { path = "../../../native/vault" }'))
file=login/'src/auth/storage.rs'
text=read(file)
text=replace(text,'codex_home.join("auth.json")','codex_home.join("account.pq")')
text=replace(text,'''        let mut file = File::open(auth_file)?;
        let mut contents = String::new();
        file.read_to_string(&mut contents)?;
        let auth_dot_json: AuthDotJson = serde_json::from_str(&contents)?;''','''        let bytes = pocket_vault::open(&std::fs::read(auth_file)?)?;
        let auth_dot_json: AuthDotJson = serde_json::from_slice(&bytes)?;''')
text=replace(text,'let json_data = serde_json::to_string_pretty(auth_dot_json)?;', '''let protected = pocket_vault::seal(&serde_json::to_vec(auth_dot_json)?)?;
        let pending = auth_file.with_extension("part");''')
text=replace(text,'''let mut file = options.open(auth_file)?;
        file.write_all(json_data.as_bytes())?;
        file.flush()?;''','''let mut file = options.open(&pending)?;
        file.write_all(&protected)?;
        file.sync_all()?;
        drop(file);
        std::fs::rename(&pending, &auth_file)?;''')
write(file,text)
stage(tool/'src-tokio-tungstenite',base/'ws')
file=base/'ws/Cargo.toml'
text=re.sub(r'git = "https://github.com/openai-oss-forks/tungstenite-rs"\nrev = "[a-f0-9]+"','path = "../tool/src-tungstenite-rs"',read(file))
write(file,text)
text=read(root/'native/Cargo.toml').split('[patch."https://github.com/openai/codex.git"]')[0]
text=local_deps(text,out)
text=text.replace('../third_party','../../third_party').replace('[lib]','[lib]\npath = "../../native/src/lib.rs"')
text=text.replace('[dependencies]','[dependencies]\npocket-vault = { path = "../../native/vault" }')
text=re.sub(r'^tungstenite = \{ git = .+','tungstenite = { path = "../tool/src-tungstenite-rs" }',text,flags=re.M)
text=re.sub(r'^tokio-tungstenite = \{ git = .+','tokio-tungstenite = { path = "../ws" }',text,flags=re.M)
text=text.replace('lto = "thin"','lto = false').replace('codegen-units = 1','codegen-units = 16').replace('debug = "line-tables-only"','debug = false\nopt-level = 1\nstrip = "debuginfo"')
write(out/'Cargo.toml',text)
# Retain every crates.io pin and checksum. Git sources are now local paths.
if not (out/'Cargo.lock').exists():
    lock=re.sub(r'^source = "git\+.*\n','',read(root/'native/Cargo.lock'),flags=re.M)
    write(out/'Cargo.lock',lock)
print('Prepared Android Codex',rev)
