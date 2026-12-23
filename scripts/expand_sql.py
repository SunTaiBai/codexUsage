"""Use SQLx's public constructor with identical input files when host migrate! crashes on Windows GNU."""
from pathlib import Path
import re, json
root=Path(__file__).resolve().parent.parent
src=root/'.local/tool/codex/codex-rs/state/src/migrations.rs'
dst=root/'.local/engine/state/src/migrations.rs'
def emit(m):
    name, folder=m.groups()
    files=sorted((dst.parent.parent/folder).glob('*.sql'),key=lambda f:int(f.name.split('_')[0]))
    assert files
    statements=[]
    for f in files:
        parsed=re.fullmatch(r'(\d+)_([A-Za-z0-9_]+)\.sql',f.name)
        assert parsed,f
        version=int(parsed[1])
        description=json.dumps(parsed[2].replace('_',' '))
        no_tx=str(f.read_bytes().startswith(b'-- no-transaction')).lower()
        statements.append(f'''::sqlx::migrate::Migration::new({version}, Cow::Borrowed({description}),
            ::sqlx::migrate::MigrationType::Simple,
            ::sqlx::SqlStr::from_static(include_str!("../{folder}/{f.name}")), {no_tx})''')
    return (f'pub(crate) static {name}: std::sync::LazyLock<Migrator> = std::sync::LazyLock::new(|| Migrator {{\n'
            '    migrations: Cow::Owned(vec![\n'+',\n'.join(statements)+'\n    ]),\n'
            '    ..Migrator::DEFAULT\n});')
text,n=re.subn(r'pub\(crate\) static (\w+): Migrator = sqlx::migrate!\("\./(\w+)"\);',emit,src.read_text(encoding='utf8'))
assert n==6
dst.write_text(text,encoding='utf8',newline='\n')

# Explicit SqliteRow implementations for the three simple, unannotated FromRow derives.
for path, name in [('state/src/model/log.rs','LogRow'),('state/src/runtime/logs.rs','FeedbackLogRow'),
                   ('thread-store/src/local/thread_history/read.rs','StoredSummaryColumns')]:
    target=root/'.local/engine'/path
    s=(root/'.local/tool/codex/codex-rs'/path).read_text(encoding='utf8')
    fields=re.search('struct '+name+r' \{([^}]+)\}',s)[1].strip().splitlines()
    keys=[re.fullmatch(r'(?:pub )?(\w+): (?:Option<)?(?:i64|String)>?,',line.strip())[1] for line in fields]
    s=s.replace('use sqlx::FromRow;','').replace('#[derive(sqlx::FromRow)]','').replace('Debug, FromRow','Debug')
    s+="\nimpl<'r> sqlx::FromRow<'r, sqlx::sqlite::SqliteRow> for "+name+""" {
        fn from_row(row: &'r sqlx::sqlite::SqliteRow) -> std::result::Result<Self,sqlx::Error> {
            Ok(Self {
    """+''.join(f'{k}:sqlx::Row::try_get(row,"{k}")?,\n' for k in keys)+'})\n}\n}\n'
    target.write_text(s,encoding='utf8',newline='\n')
