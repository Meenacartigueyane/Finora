param(
    [switch]$CheckDb,
    [switch]$UseMaven
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$jarPath = Join-Path $projectRoot 'target\finora-1.0.0.jar'

if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    Write-Error "Java was not found on PATH. Ask an administrator to install JDK 17 LTS and configure JAVA_HOME / PATH system-wide."
    exit 1
}

if (-not $env:DB_URL -or [string]::IsNullOrWhiteSpace($env:DB_URL)) {
    $env:DB_URL = 'jdbc:mysql://localhost:3306/finora?allowPublicKeyRetrieval=true&serverTimezone=UTC'
}
if (-not $env:DB_USER -or [string]::IsNullOrWhiteSpace($env:DB_USER)) {
    $inputUser = Read-Host 'MySQL username (press Enter for root)'
    $env:DB_USER = if ([string]::IsNullOrWhiteSpace($inputUser)) { 'root' } else { $inputUser.Trim() }
}

$promptedPassword = $false
if (-not $env:DB_PASSWORD) {
    $securePw = Read-Host "MySQL password for '$($env:DB_USER)' (input hidden, not saved)" -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePw)
    try {
        $env:DB_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
    $promptedPassword = $true
}

if (-not $env:HOST -or [string]::IsNullOrWhiteSpace($env:HOST)) {
    $env:HOST = '127.0.0.1'
}
if (-not $env:PORT -or [string]::IsNullOrWhiteSpace($env:PORT)) {
    $env:PORT = '7070'
}
if (-not $env:COOKIE_SECURE -or [string]::IsNullOrWhiteSpace($env:COOKIE_SECURE)) {
    $env:COOKIE_SECURE = 'false'
}

Push-Location $projectRoot
try {
    if (-not $UseMaven -and (Test-Path $jarPath)) {
        $argsList = @('-jar', $jarPath)
        if ($CheckDb) { $argsList += '--check-db' }
        & java @argsList
    } else {
        if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
            Write-Error "Prebuilt JAR not found at '$jarPath' and Maven ('mvn') is not on PATH. Build the JAR as the project owner or configure Maven system-wide."
            exit 1
        }
        if ($CheckDb) {
            & mvn compile exec:java '-Dexec.args=--check-db'
        } else {
            & mvn compile exec:java
        }
    }
    exit $LASTEXITCODE
} finally {
    Pop-Location
    if ($promptedPassword) {
        Remove-Item Env:DB_PASSWORD -ErrorAction SilentlyContinue
    }
}
