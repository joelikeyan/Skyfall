# Stage pinned local Android dependencies. This helper never connects to a device.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$VoiceDirectory,
    [string]$X64Directory,
    [string]$NdkPath
)
$ErrorActionPreference = 'Stop'

function Get-CheckedInput([string]$Directory, [string]$File, [string]$Sha256) {
    $path = (Resolve-Path -LiteralPath (Join-Path $Directory $File)).Path
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $Sha256) {
        throw "Unexpected SHA-256 for $File"
    }
    return $path
}
function Copy-AndroidInput([string]$Source, [string]$Destination) {
    $out = Join-Path $PSScriptRoot $Destination
    [void][IO.Directory]::CreateDirectory((Split-Path -Parent $out))
    Copy-Item -LiteralPath $Source -Destination $out
}
$vosk = Get-CheckedInput $VoiceDirectory 'vosk-android-0.3.75.aar' 'ab2f8b91ac8051561aa325546b35fed9a68b36b8121bac5c6fb927525c4adfad'
$jna = Get-CheckedInput $VoiceDirectory 'jna-5.18.1.aar' '7f053e3ec99e14dd71259c82c1c8a02738d64a13c31226b2acc170f3060951e0'
$english = Get-CheckedInput $VoiceDirectory 'en.zip' '30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498'
Copy-AndroidInput $vosk 'voice/vosk-android-0.3.75.aar'
Copy-AndroidInput $jna 'voice/jna-5.18.1.aar'
Copy-AndroidInput $english 'workspace/assets/skyfall-en.zip'
Write-Output 'Verified the Android voice libraries and English model.'

if ($X64Directory) {
    # Windows tar.exe (libarchive) supports ar and xz. Extract only the selected files.
    function Expand-TermuxInput([string]$Name, [string]$Digest, [hashtable]$Files) {
        $deb = Get-CheckedInput $X64Directory "$Name.deb" $Digest
        $tmp = Join-Path $PSScriptRoot ("build/runtime-staging/" + $Name)
        [void][IO.Directory]::CreateDirectory($tmp)
        & tar.exe -xf $deb -C $tmp data.tar.xz
        if ($LASTEXITCODE) { throw "Could not read $Name" }
        foreach ($file in $Files.Keys) {
            $member = "./data/data/com.termux/files/usr/$file"
            & tar.exe -xf (Join-Path $tmp 'data.tar.xz') -C $tmp $member
            if ($LASTEXITCODE) { throw "Missing $member" }
            Copy-AndroidInput (Join-Path $tmp $member) ("src/main/jniLibs/x86_64/" + $Files[$file])
        }
    }
    $rootfs = Get-CheckedInput $X64Directory 'alpine.tgz' 'c5ca053cfe1d85c5b96dff8b9bc57045f7f184a30ffb6b65776409ca90388677'
    Copy-AndroidInput $rootfs 'src/main/assets/linux/alpine-minirootfs-3.24.2-x86_64.tgz'
    Expand-TermuxInput 'proot' '0a50677953d87827cd24dc7c049496dc5fdd823656096cac74630b2a7ca32f93' @{
        'bin/proot'='libproot.so'
        'libexec/proot/loader'='libproot-loader.so'
    }
    Expand-TermuxInput 'libandroid-shmem' 'ffa9e4c87467b158b148d0ff92dda796aa038276c2075af3269cdcdb06f25797' @{
        'lib/libandroid-shmem.so'='libandroid-shmem.so'
    }
    Expand-TermuxInput 'libtalloc' '55769ac31bb6ff4ac4ef3df9e12d4d78a48ac788047d3b45581bdcf577c93fff' @{
        'lib/libtalloc.so.2.6.0'='libtalloc.so'
    }
    Write-Output 'Verified and staged the experimental x86_64 runtime.'
}
if ($NdkPath) {
    $cc = (Resolve-Path -LiteralPath (Join-Path $NdkPath 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe')).Path
    $native = Join-Path $PSScriptRoot 'workspace/native'
    $headers = Join-Path $PSScriptRoot 'workspace/third_party/sherpa-onnx'
    $targets = @{'arm64-v8a'='aarch64-linux-android30'}
    if ($X64Directory) { $targets['x86_64']='x86_64-linux-android30' }
    foreach ($abi in $targets.Keys) {
        $dir = Join-Path $PSScriptRoot "src/main/jniLibs/$abi"
        [void][IO.Directory]::CreateDirectory($dir)
        $flags = @("--target=$($targets[$abi])", '-O2', '-Wall', '-Wl,-z,max-page-size=16384')
        & $cc @flags -shared -fPIC -o "$dir/libbuddypty.so" "$native/pty.c"
        if ($LASTEXITCODE) { throw "Could not build $abi terminal helper" }
        & $cc @flags -fPIE -pie "-I$headers" -o "$dir/libbuddystt.so" "$native/stt.c" -ldl
        if ($LASTEXITCODE) { throw "Could not build $abi dictation helper" }
        & $cc @flags -shared -fPIC '-fvisibility=hidden' '-Wl,-soname,libOpenCL.so' '-Wl,-Bsymbolic' '-Wl,--no-undefined' -o "$dir/libbuddyopencl.so" "$native/clshim.c" -ldl
        if ($LASTEXITCODE) { throw "Could not build $abi OpenCL helper" }
    }
} else {
    Write-Warning 'Native workspace helpers were not built. Supply -NdkPath before packaging for a device.'
}
