# Downloads the Indian-English Vosk model (Apache 2.0) used by the offline voice trigger.
$ErrorActionPreference = "Stop"
$name = "vosk-model-small-en-in-0.4"
$root = Split-Path -Parent $PSScriptRoot
$dest = Join-Path $root "app\src\main\assets\model-en-in"
$zip = Join-Path $env:TEMP "$name.zip"
Invoke-WebRequest "https://alphacephei.com/vosk/models/$name.zip" -OutFile $zip
Expand-Archive $zip -DestinationPath $env:TEMP -Force
New-Item -ItemType Directory -Force (Split-Path $dest) | Out-Null
Move-Item (Join-Path $env:TEMP $name) $dest
Write-Host "Model ready in $dest"
