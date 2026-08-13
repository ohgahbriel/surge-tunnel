<#
  Surge Tunnel - Windows full-tunnel launcher

  Routes ALL of this PC's traffic through the phone's SOCKS5 proxy so nothing
  leaks out the raw hotspot path. Everything the phone sends out is re-opened by
  the phone's own network stack, so it carries the phone's TTL and counts as
  normal phone data instead of tethered "hotspot" data.

  It drives sing-box (https://github.com/SagerNet/sing-box), a single binary that
  creates the TUN adapter and manages routes, DNS and leak-prevention itself.
  sing-box is downloaded once into %LOCALAPPDATA%\SurgeTunnel.

  Usage (from a normal PowerShell; it self-elevates):
     .\fulltunnel.ps1 -ProxyHost 192.168.43.1
     .\fulltunnel.ps1 -ProxyHost 192.168.43.1 -SocksPort 1080 -User u -Pass p

  Stop it with Ctrl+C in its window. sing-box restores your routing on exit.
#>

param(
    [Parameter(Mandatory = $true)] [string] $ProxyHost,
    [int] $SocksPort = 1080,
    [string] $User = "",
    [string] $Pass = ""
)

$ErrorActionPreference = "Stop"

# --- Re-launch elevated: creating a TUN adapter and routes needs admin. --------
$isAdmin = ([Security.Principal.WindowsPrincipal] `
    [Security.Principal.WindowsIdentity]::GetCurrent()
).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)

if (-not $isAdmin) {
    Write-Host "Requesting administrator rights (needed to create the tunnel adapter)..."
    $argList = @(
        "-NoProfile", "-ExecutionPolicy", "Bypass",
        "-File", "`"$PSCommandPath`"",
        "-ProxyHost", $ProxyHost,
        "-SocksPort", $SocksPort
    )
    if ($User) { $argList += @("-User", $User, "-Pass", $Pass) }
    Start-Process -FilePath "powershell.exe" -Verb RunAs -ArgumentList $argList
    return
}

$AppDir  = Join-Path $env:LOCALAPPDATA "SurgeTunnel"
$BinExe  = Join-Path $AppDir "sing-box.exe"
$CfgPath = Join-Path $AppDir "surge-config.json"
New-Item -ItemType Directory -Force -Path $AppDir | Out-Null

# --- One-time: fetch sing-box (bundles the wintun TUN driver). -----------------
if (-not (Test-Path $BinExe)) {
    Write-Host "First run: downloading sing-box (one time)..."
    $headers = @{ "User-Agent" = "SurgeTunnel" }
    $rel = Invoke-RestMethod -Headers $headers `
        -Uri "https://api.github.com/repos/SagerNet/sing-box/releases/latest"
    $asset = $rel.assets | Where-Object { $_.name -like "*windows-amd64.zip" } | Select-Object -First 1
    if (-not $asset) { throw "Could not find a sing-box windows-amd64 build to download." }

    $zip = Join-Path $AppDir "sing-box.zip"
    Invoke-WebRequest -Headers $headers -Uri $asset.browser_download_url -OutFile $zip
    $extract = Join-Path $AppDir "extract"
    if (Test-Path $extract) { Remove-Item -Recurse -Force $extract }
    Expand-Archive -Path $zip -DestinationPath $extract -Force

    $found = Get-ChildItem -Path $extract -Recurse -Filter "sing-box.exe" | Select-Object -First 1
    if (-not $found) { throw "sing-box.exe was not found in the downloaded archive." }
    Copy-Item $found.FullName $BinExe -Force
    Remove-Item -Recurse -Force $extract, $zip -ErrorAction SilentlyContinue
    Write-Host "sing-box installed."
}

# --- Write the config: TUN in -> SOCKS5 out, DNS over the tunnel. --------------
# route.rules pins the phone's own IP to a direct route so the tunnel can still
# reach the proxy. auto_route + strict_route make sing-box own the default route
# and block leaks. DNS goes out as DoH over the SOCKS tunnel, so it never leaks.
$socksOut = @{
    type        = "socks"
    tag         = "socks-out"
    server      = $ProxyHost
    server_port = $SocksPort
    version     = "5"
}
if ($User) {
    $socksOut.username = $User
    $socksOut.password = $Pass
}

$config = @{
    log = @{ level = "warn" }
    dns = @{
        servers = @(
            @{ tag = "proxy-dns"; address = "https://1.1.1.1/dns-query"; detour = "socks-out" }
        )
        final    = "proxy-dns"
        strategy = "ipv4_only"
    }
    inbounds = @(
        @{
            type           = "tun"
            tag            = "tun-in"
            interface_name = "surge0"
            inet4_address  = "172.19.0.1/30"
            auto_route     = $true
            strict_route   = $true
            stack          = "system"
            sniff          = $true
        }
    )
    outbounds = @(
        $socksOut,
        @{ type = "direct"; tag = "direct-out" }
    )
    route = @{
        rules = @(
            @{ ip_cidr = @("$ProxyHost/32"); outbound = "direct-out" }
        )
        final                 = "socks-out"
        auto_detect_interface = $true
    }
}

$config | ConvertTo-Json -Depth 10 | Out-File -FilePath $CfgPath -Encoding utf8

Write-Host ""
Write-Host "Surge Tunnel full-tunnel is starting."
Write-Host "  Proxy:  socks5://${ProxyHost}:${SocksPort}"
Write-Host "  All PC traffic now exits through your phone."
Write-Host "  Keep this window open. Press Ctrl+C here to stop and restore normal routing."
Write-Host ""

& $BinExe run -c $CfgPath
