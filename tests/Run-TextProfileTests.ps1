param(
    [string]$JavaDirectory = 'C:\Program Files\Java\jdk-21',
    [string]$AuditDirectory
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($AuditDirectory)) {
    $AuditDirectory = Join-Path (Join-Path $root 'target\textprofile-tests') ([Guid]::NewGuid().ToString('N'))
}
$AuditDirectory = [IO.Path]::GetFullPath($AuditDirectory)
$desktop = Join-Path $root 'target\desktop'
$jar = Join-Path $desktop 'ki-oberflaeche.jar'
if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Zuerst Build-KI.ps1 ausführen.' }
New-Item -ItemType Directory -Force -Path $AuditDirectory | Out-Null
$classpath = "$jar;$desktop\lib\*"
& (Join-Path $JavaDirectory 'bin\javac.exe') -encoding UTF-8 -cp $classpath -d $AuditDirectory (Join-Path $PSScriptRoot 'TextProfileRegression.java')
if ($LASTEXITCODE -ne 0) { throw 'Testquellen konnten nicht kompiliert werden.' }
& (Join-Path $JavaDirectory 'bin\java.exe') -cp "$classpath;$AuditDirectory" TextProfileRegression $AuditDirectory
if ($LASTEXITCODE -ne 0) { throw 'Textprofil-Regression fehlgeschlagen.' }
