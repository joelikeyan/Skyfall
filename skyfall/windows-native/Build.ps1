param([switch]$Tests, [ValidatePattern('^[A-Za-z0-9_-]+$')][string]$Name="Skyfall")
$ErrorActionPreference = "Stop"
Push-Location $PSScriptRoot
try {
    $fx = "$env:windir\Microsoft.NET\Framework64\v4.0.30319"
    $speech = (Get-ChildItem "$env:windir\Microsoft.NET\assembly\GAC_MSIL\System.Speech\v4.0_4.0.0.0__31bf3856ad364e35\System.Speech.dll").FullName
    $refs = @("System","System.Core","System.Web.Extensions","System.Drawing","System.Windows.Forms","System.Xaml","System.Net.Http","System.Xml","System.Xml.Linq") | ForEach-Object { "/reference:$fx\$_.dll" }
    $refs += @("WindowsBase","PresentationCore","PresentationFramework","UIAutomationClient","UIAutomationTypes") | ForEach-Object { "/reference:$fx\WPF\$_.dll" }
    $sources = @("App.cs","Computer.cs","Engine.cs","Planner.cs","Run.cs","Auto.cs","DesktopGlow.cs")
    if ($Tests) { $refs += "/define:TEST"; $sources += @("Tests.cs","LiveChecks.cs") }
    & "$fx\csc.exe" /nologo /optimize+ /target:winexe /platform:x64 /codepage:65001 /win32icon:Skyfall.ico "/out:$Name.exe" /resource:Window.xaml /resource:icon.png /resource:meteor_shower.png /resource:LICENSE "/reference:$speech" @refs @sources
    if ($LASTEXITCODE) { throw 'Compilation failed' }
    Get-FileHash ".\$Name.exe"
} finally { Pop-Location }
