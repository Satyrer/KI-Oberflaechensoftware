param(
    [string]$JavaDirectory='C:\Program Files\Java\jdk-21',
    [string]$Python=(Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\dependencies\python\python.exe')
)
$ErrorActionPreference='Stop'
$project=Split-Path -Parent $PSScriptRoot
$audit=Join-Path $project 'target\figure-api-tests'
[void][IO.Directory]::CreateDirectory($audit)
$classpath="$(Join-Path $project 'target\desktop\ki-oberflaeche.jar');$(Join-Path $project 'target\desktop\lib\*');$audit"
& (Join-Path $JavaDirectory 'bin\javac.exe') -encoding UTF-8 -cp $classpath -d $audit (Join-Path $PSScriptRoot 'FigureApiIntegration.java')
if ($LASTEXITCODE) { throw 'Der Bilddienst-Test konnte nicht kompiliert werden.' }
& (Join-Path $JavaDirectory 'bin\java.exe') -cp $classpath kioberflaeche.controller.FigureApiIntegration $Python $project *> (Join-Path $audit 'Integration.log')
Get-Content -LiteralPath (Join-Path $audit 'Integration.log')
if ($LASTEXITCODE) { throw 'Die Bilddienst-Integration ist fehlgeschlagen.' }
