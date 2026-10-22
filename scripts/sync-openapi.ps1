# Backend'in openapi.json dosyasını Android projesine kopyalar.
# Kullanım (kilya_android klasöründe):  .\scripts\sync-openapi.ps1
# Ardından:  .\gradlew :api:build  (istemci yeniden üretilir)
#
# Backend klasörü varsayılan olarak ..\..\Backend\kilya-backend; farklıysa:
#   .\scripts\sync-openapi.ps1 -Backend C:\yol\kilya-backend

param(
    [string]$Backend = (Join-Path $PSScriptRoot '..\..\..\Backend\kilya-backend')
)

$ErrorActionPreference = 'Stop'
$source = Join-Path $Backend 'openapi.json'
$target = Join-Path $PSScriptRoot '..\api\openapi.json'

if (-not (Test-Path $source)) {
    throw "Bulunamadı: $source. -Backend parametresiyle backend klasörünü ver."
}

# Backend tarafında dosyanın kodla uyumlu olduğundan emin ol:
#   cd <backend>; npm run openapi:check   (güncel değilse: npm run openapi)
Copy-Item -Path $source -Destination $target -Force

$changed = git -C (Join-Path $PSScriptRoot '..') status --porcelain -- api/openapi.json
if ($changed) {
    Write-Host 'api/openapi.json güncellendi. Şimdi: .\gradlew :api:build' -ForegroundColor Yellow
} else {
    Write-Host 'api/openapi.json zaten güncel.' -ForegroundColor Green
}
