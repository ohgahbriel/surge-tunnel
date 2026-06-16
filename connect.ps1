# Surge Tunnel — Proxy Connect (Windows)
# Usage (PowerShell): . .\connect.ps1 192.168.1.x [user:code]
#                     . .\connect.ps1                  (will prompt)
# The optional access code is shown in the app when "Require access code" is on.

param([string]$IP = "", [string]$Cred = "")

if (-not $IP) {
    $IP = Read-Host "Surge Tunnel IP"
}

$HTTP_PORT  = 8080
$SOCKS5_PORT = 1080

# Prefix "user:pass@" only when an access code was supplied.
$AUTH = ""
if ($Cred) { $AUTH = "${Cred}@" }

# ── Environment variables (current session) ───────────────────────────────────
$env:http_proxy  = "http://${AUTH}${IP}:${HTTP_PORT}"
$env:https_proxy = "http://${AUTH}${IP}:${HTTP_PORT}"
$env:HTTP_PROXY  = "http://${AUTH}${IP}:${HTTP_PORT}"
$env:HTTPS_PROXY = "http://${AUTH}${IP}:${HTTP_PORT}"
$env:ALL_PROXY   = "socks5://${AUTH}${IP}:${SOCKS5_PORT}"
$env:all_proxy   = "socks5://${AUTH}${IP}:${SOCKS5_PORT}"
$env:no_proxy    = "localhost,127.0.0.1"
$env:NO_PROXY    = "localhost,127.0.0.1"

# ── System-wide proxy (IE / Windows Settings / most apps) ─────────────────────
$reg = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings'
Set-ItemProperty -Path $reg -Name ProxyEnable   -Value 1
Set-ItemProperty -Path $reg -Name ProxyServer   -Value "${IP}:${HTTP_PORT}"
Set-ItemProperty -Path $reg -Name ProxyOverride -Value "localhost;127.0.0.1;<local>"

# Notify WinINet so browsers pick up the change immediately
Add-Type -TypeDefinition @"
using System.Runtime.InteropServices;
public class WinINet {
    [DllImport("wininet.dll")]
    public static extern bool InternetSetOption(int h, int opt, int buf, int len);
}
"@
[WinINet]::InternetSetOption(0, 37, 0, 0) | Out-Null  # INTERNET_OPTION_SETTINGS_CHANGED
[WinINet]::InternetSetOption(0, 39, 0, 0) | Out-Null  # INTERNET_OPTION_REFRESH

Write-Host "[surge-tunnel] System proxy → ${IP}:${HTTP_PORT}"
Write-Host "[surge-tunnel] Connected.  HTTP :${HTTP_PORT}  SOCKS5 :${SOCKS5_PORT}"
Write-Host "[surge-tunnel] To disconnect: . .\disconnect.ps1"
