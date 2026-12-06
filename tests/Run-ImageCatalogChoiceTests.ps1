param([string]$AuditDirectory, [string]$JavaDirectory='C:\Program Files\Java\jdk-21')
$ErrorActionPreference='Stop'
$project=Split-Path -Parent $PSScriptRoot
if (-not $AuditDirectory) { $AuditDirectory=Join-Path $project 'target\image-catalog-tests' }
New-Item -Path $AuditDirectory -ItemType Directory -Force | Out-Null
$desktop=Join-Path $project 'target\desktop'
$classpath="$desktop\ki-oberflaeche.jar;$desktop\lib\*;$AuditDirectory"
& (Join-Path $JavaDirectory 'bin\javac.exe') -encoding UTF-8 -cp $classpath -d $AuditDirectory (Join-Path $PSScriptRoot 'ImageCatalogChoiceRegression.java')
if ($LASTEXITCODE -ne 0) {throw 'Bildkatalog-Prüfung konnte nicht kompiliert werden.'}
& (Join-Path $JavaDirectory 'bin\java.exe') -cp $classpath kioberflaeche.controller.ImageCatalogChoiceRegression $AuditDirectory
if ($LASTEXITCODE -ne 0) {throw 'Bildkatalog-Prüfung fehlgeschlagen.'}
