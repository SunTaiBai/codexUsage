# Run with PowerShell 7 from an Android / Rust developer shell.
[CmdletBinding()]
param([string]$Python='python',[int]$Jobs=2,[switch]$StageOnly)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $root
$local=Join-Path $root '.local'
$tool=Join-Path $local 'tool'
$ndk=Join-Path $env:ANDROID_HOME 'ndk\28.2.13676358'
$bin=Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin'
if (!(Test-Path -LiteralPath "$bin\aarch64-linux-android29-clang.cmd")) {throw "NDK 28.2.13676358 not found at $ndk"}
function Confirm-QuotaCommand {
    if ($LASTEXITCODE -ne 0) {throw "Tool failed with status $LASTEXITCODE"}
}
function Get-QuotaSource([string]$Name,[string]$Repository,[string]$Commit) {
    $dest=Join-Path $tool $Name
    if (Test-Path -LiteralPath "$dest\Cargo.toml") {return}
    if (!(Test-Path -LiteralPath "$dest\.git")) {
        & git init $dest
        Confirm-QuotaCommand
        & git -C $dest remote add origin "https://github.com/$Repository.git"
        Confirm-QuotaCommand
    }
    $head=& git -C $dest rev-parse --verify -q HEAD
    if(!$head){
        & git -C $dest -c core.longpaths=true fetch --no-tags --depth=1 origin $Commit
        Confirm-QuotaCommand
        & git -C $dest -c core.longpaths=true -c core.autocrlf=false checkout --detach FETCH_HEAD
        Confirm-QuotaCommand
    }
    if ((& git -C $dest rev-parse HEAD) -ne $Commit) {throw "Incorrect checkout in $dest"}
}
if (!$StageOnly) {
    New-Item -ItemType Directory -Path $tool -Force | Out-Null
    Get-QuotaSource 'codex' 'openai/codex' '3ba0f711642a888aec92a611a3f3b2211157ff89'
    Get-QuotaSource 'src-nucleo' 'helix-editor/nucleo' '4253de9faabb4e5c6d81d946a5e35a90f87347ee'
    Get-QuotaSource 'src-tungstenite-rs' 'openai-oss-forks/tungstenite-rs' '4fffad30fe373adbdcffab9545e9e9bf4f2fc19f'
    Get-QuotaSource 'src-tokio-tungstenite' 'openai-oss-forks/tokio-tungstenite' '0e5b2d73aa18dd9f0a50ee9ff199d5aef7594186'
    & $Python scripts/prepare_native.py
    Confirm-QuotaCommand
    & $Python scripts/localize_age.py
    Confirm-QuotaCommand
    & $Python scripts/expand_sql.py
    Confirm-QuotaCommand
    $env:ANDROID_NDK_HOME=$ndk
    $env:ANDROID_NDK_ROOT=$ndk
    $env:CC_aarch64_linux_android="$bin\aarch64-linux-android29-clang.cmd"
    $env:CXX_aarch64_linux_android="$bin\aarch64-linux-android29-clang++.cmd"
    $env:AR_aarch64_linux_android="$bin\llvm-ar.exe"
    $env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$env:CC_aarch64_linux_android
    $env:CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS='-C link-arg=-Wl,-z,max-page-size=16384'
    $env:CARGO_TARGET_DIR="$local\target"
    $env:Path="$env:ANDROID_HOME\cmake\3.22.1\bin;$bin;$env:Path"
    $env:CARGO_BUILD_JOBS=$Jobs
    if ((& rustc -vV | Select-String 'host: x86_64-pc-windows-gnu')) {
        New-Item -ItemType Directory -Path "$tool\bin" -Force | Out-Null
        Copy-Item -LiteralPath "$bin\llvm-dlltool.exe" -Destination "$tool\bin\dlltool.exe"
        $env:Path="$tool\bin;$env:Path"
        $env:CC_x86_64_pc_windows_gnu="$bin\clang.exe"
        $env:AR_x86_64_pc_windows_gnu="$bin\llvm-ar.exe"
        $headers="$tool\zig\ziglang\lib\libc\include\any-windows-any"
        if (!(Test-Path -LiteralPath "$headers\stdio.h")) {
            & $Python -m pip install --only-binary=:all: --no-deps --target "$tool\zig" "ziglang==0.13.0"
            Confirm-QuotaCommand
        }
        $env:CFLAGS_x86_64_pc_windows_gnu="--target=x86_64-w64-windows-gnu -isystem $headers"
    }
    & cargo build --manifest-path .local/native/Cargo.toml --target aarch64-linux-android --release
    Confirm-QuotaCommand
}
$so="$local\target\aarch64-linux-android\release\libusage_ring_codex.so"
$destDir="$local\jni\arm64-v8a"
New-Item -ItemType Directory -Path $destDir -Force | Out-Null
$output="$destDir\libusage_ring_codex.so"
& "$bin\llvm-strip.exe" --strip-unneeded $so -o $output
Confirm-QuotaCommand
$symbols=& "$bin\llvm-nm.exe" -D --defined-only $output
Confirm-QuotaCommand
foreach($fn in 'start','beginDeviceLogin','pollLogin','readRateLimits','readUsage','readModels','logout','shutdown'){
    if(!($symbols -match "Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_$fn$")){throw "Missing native export $fn"}
}
Get-FileHash -LiteralPath $output -Algorithm SHA256
Write-Host '原生候选库已生成在 .local/jni。日常发布仍使用 prebuilt/runtime.json 锁定的版本。'
