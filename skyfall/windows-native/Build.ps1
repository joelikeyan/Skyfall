param([switch]$Tests, [ValidatePattern('^[A-Za-z0-9_-]+$')][string]$Name="Skyfall", [string]$SpeechDirectory)
$ErrorActionPreference = "Stop"
if ($SpeechDirectory) { $SpeechDirectory = (Resolve-Path -LiteralPath $SpeechDirectory).Path }
Push-Location $PSScriptRoot
try {
    $fx = "$env:windir\Microsoft.NET\Framework64\v4.0.30319"
    $speech = (Get-ChildItem "$env:windir\Microsoft.NET\assembly\GAC_MSIL\System.Speech\v4.0_4.0.0.0__31bf3856ad364e35\System.Speech.dll").FullName
    $refs = @("System","System.Core","System.Web.Extensions","System.Drawing","System.Windows.Forms","System.Xaml","System.Net.Http","System.Xml","System.Xml.Linq") | ForEach-Object { "/reference:$fx\$_.dll" }
    $refs += @("WindowsBase","PresentationCore","PresentationFramework","UIAutomationClient","UIAutomationTypes") | ForEach-Object { "/reference:$fx\WPF\$_.dll" }
    $sources = @("App.cs","Computer.cs","WindowsApps.cs","Xbox.cs","XboxCatalog.cs","TaskWindows.cs","Engine.cs","Planner.cs","Run.cs","Auto.cs","DesktopGlow.cs",
        "Bar.cs","Session.cs","Guide.cs","Watch.cs","Wake.cs","Project.cs","LocalSpeech.cs","Dictation.cs","SpeechFlow.cs","TaskRoute.cs")
    $refs += "/reference:$fx\System.IO.Compression.dll"
    $refs += "/reference:$fx\Microsoft.CSharp.dll"
    $sources += "InstalledApps.cs"
    $refs += @("System.Runtime","System.Runtime.WindowsRuntime","System.Runtime.InteropServices.WindowsRuntime") | ForEach-Object { "/reference:$fx\$_.dll" }
    $refs += @("Foundation","Globalization","Graphics","Media","Storage") | ForEach-Object { "/reference:$env:windir\System32\WinMetadata\Windows.$_.winmd" }
    if ($SpeechDirectory) {
        $engine = Join-Path $SpeechDirectory "vosk-0.3.45-py3-none-win_amd64.whl"
        $model = Join-Path $SpeechDirectory "en.zip"
        if ((Get-FileHash -LiteralPath $engine -Algorithm SHA256).Hash -ne "6994ddc68556c7e5730c3b6f6bad13320e3519b13ce3ed2aa25a86724e7c10ac") { throw "Unexpected Vosk win_amd64 archive" }
        if ((Get-FileHash -LiteralPath $model -Algorithm SHA256).Hash -ne "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498") { throw "Unexpected English voice model" }
        $refs += @("/resource:$engine,VoiceRuntime","/resource:$model,EnglishModel","/resource:SPEECH-NOTICES.md")
    }
    $refs += "/resource:Bar.xaml"
    if ($Tests) { $refs += "/define:TEST"; $sources += @("Tests.cs","LiveChecks.cs","BarTests.cs","PerformanceTests.cs","RouteTests.cs") }
    & "$fx\csc.exe" /nologo /optimize+ /target:winexe /platform:x64 /codepage:65001 /win32icon:Skyfall.ico "/out:$Name.exe" /resource:Window.xaml /resource:icon.png /resource:meteor_shower.png /resource:LICENSE "/reference:$speech" @refs @sources
    if ($LASTEXITCODE) { throw 'Compilation failed' }
    Get-FileHash ".\$Name.exe"
} finally { Pop-Location }
