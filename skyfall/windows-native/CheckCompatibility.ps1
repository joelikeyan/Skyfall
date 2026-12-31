# Optional, read-only source comparison. Pass the independent Skyfall android directory.
param([Parameter(Mandatory=$true)][string]$AndroidProject)
$ErrorActionPreference="Stop"
$java=Join-Path $AndroidProject 'workspace\java\app\buddy\assistant'
$android=Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $java 'MainActivity.java')
$share=Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $java 'ShareActivity.java')
$gradle=Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $AndroidProject 'build.gradle')
$win=Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $PSScriptRoot 'Engine.cs')
$build=Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $PSScriptRoot 'Build.ps1')
$model=[regex]::Match($win,'const string Default\s*=\s*"([^"]+)"').Groups[1].Value
if (!$model -or !$android.Contains('String model = "'+$model+'"')) {throw "Default model names differ. Check the two projects."}
if (!$win.Contains("127.0.0.1:11434/api/") -or !$win.Contains("127.0.0.1:11434/v1") -or !$android.Contains(":11434/v1")) {throw "Review the Ollama endpoints."}
if (!$share.Contains("Intent.EXTRA_TEXT") -or !$share.Contains('putExtra("draft", text)')) {throw "Check Android shared-text draft handling."}
if ($build -match 'gradle|\.apk|workspace\\java' -or $gradle -match 'SkyfallWin|DesktopGlow\.cs') {throw "Cross-project build reference detected."}
"Source comparison only. No service or device connection."
"Both projects select $model"
"Windows uses Ollama loopback. Android has its own /v1 endpoint."
"Android accepts shared text into a draft. No execution state transfer."
"No direct platform references detected between build scripts."
