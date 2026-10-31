# Backend'in openapi.json dosyasını Android projesine kopyalar.
# Kullanım (kilya_android klasöründe):  .\scripts\sync-openapi.ps1
# Ardından:  .\gradlew :api:build  (istemci yeniden üretilir)
# Yalnızca kontrol (kopyalamaz; farklıysa çıkış kodu 1, İş 14.5):
#   .\scripts\sync-openapi.ps1 -Check
#
# Backend klasörü varsayılan olarak ..\..\Backend\kilya-backend; farklıysa:
#   .\scripts\sync-openapi.ps1 -Backend C:\yol\kilya-backend

param(
    [string]$Backend = (Join-Path $PSScriptRoot '..\..\..\Backend\kilya-backend'),
    [switch]$Check
)

$ErrorActionPreference = 'Stop'
$source = Join-Path $Backend 'openapi.json'
$target = Join-Path $PSScriptRoot '..\api\openapi.json'

if (-not (Test-Path $source)) {
    throw "Bulunamadı: $source. -Backend parametresiyle backend klasörünü ver."
}

if ($Check) {
    $same = (Get-FileHash $source).Hash -eq (Get-FileHash $target).Hash
    if ($same) {
        Write-Host 'api/openapi.json backend ile aynı.' -ForegroundColor Green
        exit 0
    }
    Write-Host 'api/openapi.json backend''dekinden farklı. Güncellemek için: .\scripts\sync-openapi.ps1' -ForegroundColor Red
    exit 1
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
