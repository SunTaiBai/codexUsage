#requires -Version 7.0
# Build and sign an Android update. No Rust build or key generation takes place.
[CmdletBinding()]
param([switch]$Offline, [switch]$CheckOnly, [switch]$SignOnly)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$originalEnv = @{}
foreach ($name in 'JAVA_HOME','ANDROID_HOME','GRADLE_USER_HOME','PATH','PQ_SIGNING_PASSWORD') {
    $originalEnv[$name] = [Environment]::GetEnvironmentVariable($name)
}
function Confirm-ReleaseCommand([string]$Step) {
    if ($LASTEXITCODE -ne 0) { throw "$Step 失败，退出码 $LASTEXITCODE" }
}

Push-Location -LiteralPath $root
try {
    $pin = Get-Content -Raw -LiteralPath prebuilt/runtime.json | ConvertFrom-Json
    $version = Get-Content -Raw -LiteralPath release.properties | ConvertFrom-StringData
    $code = [int]$version.versionCode
    $label = $version.versionName
    if ($code -le 1 -or $label -notmatch '^([0-9]+\.[0-9]+\.)([0-9]+)$') {
        throw '请检查 release.properties 中的版本号。'
    }
    $nextLabel = $Matches[1] + ([int]$Matches[2] + 1)
    $file = "PocketQuota-$label-arm64.apk"
    $dest = Join-Path $root "dist/$file"
    if ((Test-Path -LiteralPath $dest) -or (Test-Path -LiteralPath "$dest.sha256")) {
        throw "该版本已发布，请检查 release.properties。已保留 $file"
    }

    $keys = Join-Path $env:USERPROFILE '.android/PocketQuotaTest'
    $ks = Join-Path $keys 'test.p12'
    $pass = Join-Path $keys 'keystore.dpapi'
    foreach ($path in $ks, $pass) {
        if (!(Test-Path -LiteralPath $path -PathType Leaf)) {
            throw "找不到原签名文件 $path，请恢复原文件。不会创建新密钥。"
        }
    }
    if (!$env:ANDROID_HOME -and (Test-Path -LiteralPath local.properties)) {
        $env:ANDROID_HOME = (Get-Content -Raw -LiteralPath local.properties | ConvertFrom-StringData)['sdk.dir']
    }
    if (!$env:ANDROID_HOME) { throw '请配置 ANDROID_HOME 或 local.properties 中的 sdk.dir。' }
    $dev = Split-Path -Parent $env:ANDROID_HOME
    if (!$env:JAVA_HOME -and (Test-Path -LiteralPath "$dev/jdk-17")) {
        $env:JAVA_HOME = Get-ChildItem -LiteralPath "$dev/jdk-17" -Directory |
            Where-Object { Test-Path -LiteralPath "$($_.FullName)/bin/java.exe" } |
            Select-Object -First 1 -ExpandProperty FullName
    }
    if ($env:JAVA_HOME) { $env:PATH = "$env:JAVA_HOME\bin;$env:PATH" }
    if (!$env:GRADLE_USER_HOME -and (Test-Path -LiteralPath "$dev/gradle-home/caches")) {
        $env:GRADLE_USER_HOME = Join-Path $dev 'gradle-home'
    }
    $bt = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0'
    $signer = Join-Path $bt 'apksigner.bat'
    if (!$SignOnly) {
        $flags = @('--console=plain','--max-workers=2','-Pkotlin.compiler.execution.strategy=in-process')
        if ($Offline) { $flags += '--offline' }
        & ./gradlew.bat @flags :app:testDebugUnitTest :app:assembleRelease
        Confirm-ReleaseCommand 'Gradle 构建或单元测试'
    }

    $inputApk = Join-Path $root 'app/build/outputs/apk/release/app-release-unsigned.apk'
    $badging = & "$bt/aapt.exe" dump badging $inputApk
    Confirm-ReleaseCommand '读取 APK 包信息'
    $expected = "package: name='$($pin.applicationId)' versionCode='$code' versionName='$label'"
    if (!$badging[0].StartsWith($expected) -or ($badging -match '^application-debuggable')) {
        throw '应用包名、版本号或发布类型不符。请重新运行 scripts/build-release.ps1。'
    }
    $work = Join-Path $root "app/build/tmp/verify-release/$([guid]::NewGuid())"
    New-Item -ItemType Directory -Path $work -Force | Out-Null
    $staged = Join-Path $work $file
    $cert = Join-Path $work 'signer.der'
    $secure = Get-Content -LiteralPath $pass | ConvertTo-SecureString
    try {
        $env:PQ_SIGNING_PASSWORD = [Net.NetworkCredential]::new('', $secure).Password
        & keytool -exportcert -keystore $ks -alias pocket-test -storepass:env PQ_SIGNING_PASSWORD -file $cert
        Confirm-ReleaseCommand '读取原签名证书'
        if ((Get-FileHash -LiteralPath $cert -Algorithm SHA256).Hash -ne $pin.signerSha256) {
            throw '签名证书与原版不匹配，已停止签名。'
        }
        & $signer sign --ks $ks --ks-key-alias pocket-test --ks-pass env:PQ_SIGNING_PASSWORD --v4-signing-enabled false --out $staged $inputApk
        Confirm-ReleaseCommand 'APK 签名'
    } finally {
        $env:PQ_SIGNING_PASSWORD = $null
        $secure.Dispose()
    }
    $report = & $signer verify --verbose --print-certs $staged
    Confirm-ReleaseCommand 'APK 验签'
    if ($report -notcontains 'Number of signers: 1' -or
        $report -notcontains "Signer #1 certificate SHA-256 digest: $($pin.signerSha256)") {
        throw '成品签名与原版不匹配。'
    }
    & "$bt/zipalign.exe" -c -P 16 4 $staged
    Confirm-ReleaseCommand 'APK 对齐检查'
    $archive = [IO.Compression.ZipFile]::OpenRead($staged)
    try {
        $libs = @($archive.Entries | Where-Object { $_.FullName -like 'lib/*.so' })
        if ($libs.Count -ne 1 -or $libs[0].FullName -cne "lib/$($pin.library)") {
            throw 'APK 内的原生库列表发生变化。'
        }
        $stream = $libs[0].Open()
        try { $hash = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash }
        finally { $stream.Dispose() }
        if ($hash -ne $pin.sha256) { throw 'APK 内的 Rust 库与已保存版本不同。' }
    } finally { $archive.Dispose() }
    Write-Host "已验证 $($pin.applicationId) $label ($code)，原签名及 ARM64 库均匹配。"
    if ($CheckOnly) {
        Write-Host "仅验证，未发布或递增版本号。测试包位于 $staged"
        return
    }
    New-Item -ItemType Directory -Path (Split-Path -Parent $dest) -Force | Out-Null
    $digest = (Get-FileHash -LiteralPath $staged -Algorithm SHA256).Hash.ToLowerInvariant()
    "$digest  $file" | Set-Content -LiteralPath "$staged.sha256" -Encoding ascii
    [IO.File]::Move($staged, $dest)
    [IO.File]::Move("$staged.sha256", "$dest.sha256")
    $lines = Get-Content -LiteralPath release.properties
    $lines -replace '^versionCode=.*$', "versionCode=$($code+1)" -replace '^versionName=.*$', "versionName=$nextLabel" |
        Set-Content -LiteralPath release.properties -Encoding ascii
    Write-Host "覆盖安装包已生成 $dest"
} finally {
    foreach ($name in $originalEnv.Keys) {
        [Environment]::SetEnvironmentVariable($name, $originalEnv[$name], 'Process')
    }
    Pop-Location
}
