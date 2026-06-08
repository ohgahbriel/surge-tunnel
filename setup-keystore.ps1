# Surge Tunnel — Play Store Release Setup
# Run this script to generate a keystore and GitHub Secrets commands.

param(
    [string]$KeystorePath = "surge_tunnel.keystore",
    [string]$Alias = "surge_tunnel",
    [SecureString]$KeystorePassword = $(Read-Host -AsSecureString "Keystore password (min 6 chars)"),
    [SecureString]$KeyPassword = $KeystorePassword
)

# Requires JDK (keytool). If you don't have Java installed:
#   Option A: Install a JDK from https://adoptium.net
#   Option B: Use Android Studio's bundled JDK
#     $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
#     Then re-run this script.

$keytool = Get-Command keytool -ErrorAction SilentlyContinue
if (-not $keytool) {
    # Try Android Studio's JDK
    $studioJbr = "C:\Program Files\Android\Android Studio\jbr\bin"
    if (Test-Path "$studioJbr\keytool.exe") {
        $keytool = "$studioJbr\keytool.exe"
    } else {
        Write-Error "keytool not found. Install JDK 17+ and ensure it's in PATH."
        exit 1
    }
}

$pw = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
    [Runtime.InteropServices.Marshal]::SecureStringToBSTR($KeystorePassword)
)
$kpw = if ($KeyPassword -eq $KeystorePassword) { $pw } else {
    [Runtime.InteropServices.Marshal]::PtrToStringAuto(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($KeyPassword)
    )
}

# Generate keystore
Write-Host "Generating keystore at $KeystorePath ..."
& $keytool -genkey -v `
    -keystore $KeystorePath `
    -alias $Alias `
    -keyalg RSA `
    -keysize 2048 `
    -validity 10000 `
    -storepass $pw `
    -keypass $kpw `
    -dname "CN=Surge Tunnel, O=ohgahbriel, C=US"

if ($LASTEXITCODE -ne 0) {
    Write-Error "Keystore generation failed."
    exit 1
}

# Base64 encode
$bytes = [IO.File]::ReadAllBytes((Get-Item $KeystorePath).FullName)
$b64 = [Convert]::ToBase64String($bytes)

Write-Host "`n=== GitHub Secrets Commands ==="
Write-Host "Run these in your repo root (requires gh CLI and auth):"
Write-Host "`ngh secret set KEYSTORE_BASE64 --body '$b64'"
Write-Host "gh secret set KEYSTORE_PASSWORD --body '$pw'"
Write-Host "gh secret set KEY_ALIAS --body '$Alias'"
Write-Host "gh secret set KEY_PASSWORD --body '$kpw'"
Write-Host "`nKeystore file: $KeystorePath (back this up safely!)"
Write-Host "Done."
