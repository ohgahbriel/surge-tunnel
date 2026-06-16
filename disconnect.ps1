# Surge Tunnel — Proxy Disconnect (Windows)
# Usage: . .\disconnect.ps1

$env:http_proxy  = ""
$env:https_proxy = ""
$env:HTTP_PROXY  = ""
$env:HTTPS_PROXY = ""
$env:ALL_PROXY   = ""
$env:all_proxy   = ""
$env:no_proxy    = ""
$env:NO_PROXY    = ""

$reg = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings'
Set-ItemProperty -Path $reg -Name ProxyEnable -Value 0
Remove-ItemProperty -Path $reg -Name ProxyServer -ErrorAction SilentlyContinue

Add-Type -TypeDefinition @"
using System.Runtime.InteropServices;
public class WinINet {
    [DllImport("wininet.dll")]
    public static extern bool InternetSetOption(int h, int opt, int buf, int len);
}
"@
[WinINet]::InternetSetOption(0, 37, 0, 0) | Out-Null
[WinINet]::InternetSetOption(0, 39, 0, 0) | Out-Null

Write-Host "[surge-tunnel] Disconnected."
