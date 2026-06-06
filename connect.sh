#!/usr/bin/env bash
# WiFi Share — Proxy Connect
# Usage:  source connect.sh 192.168.1.x
#         source connect.sh          (will prompt for IP)

IP="${1:-}"
if [ -z "$IP" ]; then
  printf "WiFi Share IP: "
  read -r IP
fi

HTTP_PORT=8080
SOCKS5_PORT=1080

# ── Environment variables (work in any shell/app launched from here) ──────────
export http_proxy="http://$IP:$HTTP_PORT"
export https_proxy="http://$IP:$HTTP_PORT"
export HTTP_PROXY="http://$IP:$HTTP_PORT"
export HTTPS_PROXY="http://$IP:$HTTP_PORT"
export ALL_PROXY="socks5://$IP:$SOCKS5_PORT"
export all_proxy="socks5://$IP:$SOCKS5_PORT"
export no_proxy="localhost,127.0.0.1,::1"
export NO_PROXY="localhost,127.0.0.1,::1"

# ── System-wide proxy (GUI apps, browser, etc.) ────────────────────────────────
case "$(uname -s)" in

  Linux)
    if command -v gsettings &>/dev/null; then
      gsettings set org.gnome.system.proxy        mode    'manual'
      gsettings set org.gnome.system.proxy.http   host    "$IP"
      gsettings set org.gnome.system.proxy.http   port    "$HTTP_PORT"
      gsettings set org.gnome.system.proxy.https  host    "$IP"
      gsettings set org.gnome.system.proxy.https  port    "$HTTP_PORT"
      gsettings set org.gnome.system.proxy.socks  host    "$IP"
      gsettings set org.gnome.system.proxy.socks  port    "$SOCKS5_PORT"
      echo "[wifishare] GNOME system proxy → $IP"
    else
      echo "[wifishare] env vars set (no gsettings found — set GUI proxy manually)"
    fi
    ;;

  Darwin)
    IFACE="$(networksetup -listallnetworkservices 2>/dev/null | grep -i wi-fi | head -1)"
    IFACE="${IFACE:-Wi-Fi}"
    networksetup -setwebproxy            "$IFACE" "$IP" "$HTTP_PORT"   off
    networksetup -setsecurewebproxy      "$IFACE" "$IP" "$HTTP_PORT"   off
    networksetup -setsocksfirewallproxy  "$IFACE" "$IP" "$SOCKS5_PORT" off
    networksetup -setwebproxystate           "$IFACE" on
    networksetup -setsecurewebproxystate     "$IFACE" on
    networksetup -setsocksfirewallproxystate "$IFACE" on
    echo "[wifishare] macOS system proxy → $IP ($IFACE)"
    ;;

  *)
    echo "[wifishare] env vars set"
    ;;
esac

echo "[wifishare] Connected.  HTTP :$HTTP_PORT  SOCKS5 :$SOCKS5_PORT"
echo "[wifishare] To disconnect: source disconnect.sh"
