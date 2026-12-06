param(
    [string]$JavaDirectory = 'C:\Program Files\Java\jdk-21',
    [string]$AuditDirectory
)
$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($AuditDirectory)) { $AuditDirectory = Join-Path $projectDirectory 'target\agent-center-tests' }
$AuditDirectory = [IO.Path]::GetFullPath($AuditDirectory)
$classesDirectory = Join-Path $AuditDirectory 'classes'
New-Item -ItemType Directory -Force -Path $classesDirectory | Out-Null
$libraryDirectory = Join-Path $projectDirectory 'target\desktop\lib'
if (-not (Test-Path -LiteralPath $libraryDirectory -PathType Container)) { throw 'JavaFX-Bibliotheken fehlen; zuerst Build-KI.ps1 ausfuehren.' }
$sourceFiles = @(Get-ChildItem -LiteralPath (Join-Path $projectDirectory 'src\main\java') -Filter '*.java' -Recurse | ForEach-Object { $_.FullName })
$sourceFiles += Join-Path $PSScriptRoot 'AgentCenterRegression.java'
& (Join-Path $JavaDirectory 'bin\javac.exe') -encoding UTF-8 -cp "$libraryDirectory\*" -d $classesDirectory @sourceFiles
if ($LASTEXITCODE -ne 0) { throw 'Testbuild fehlgeschlagen.' }
$log = Join-Path $AuditDirectory 'AgentCenterRegression.log'
& (Join-Path $JavaDirectory 'bin\java.exe') -cp "$classesDirectory;$projectDirectory\src\main\resources;$libraryDirectory\*" AgentCenterRegression $AuditDirectory *> $log
$code = $LASTEXITCODE
Get-Content -LiteralPath $log
if ($code -ne 0) { throw 'Regression fehlgeschlagen: AgentCenterRegression' }
