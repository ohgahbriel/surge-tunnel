#!/usr/bin/env bash
# Surge Tunnel — Proxy Connect
# Usage:  source connect.sh 192.168.1.x [user:code]
#         source connect.sh                 (will prompt for IP)
# The optional second argument is the access code shown in the app when
# "Require access code" is enabled (e.g. surge:123456).

IP="${1:-}"
CRED="${2:-}"
if [ -z "$IP" ]; then
  printf "Surge Tunnel IP: "
  read -r IP
fi

HTTP_PORT=8080
SOCKS5_PORT=1080

# Prefix "user:pass@" only when an access code was supplied.
AUTH=""
[ -n "$CRED" ] && AUTH="${CRED}@"

# ── Environment variables (work in any shell/app launched from here) ──────────
export http_proxy="http://${AUTH}$IP:$HTTP_PORT"
export https_proxy="http://${AUTH}$IP:$HTTP_PORT"
export HTTP_PROXY="http://${AUTH}$IP:$HTTP_PORT"
export HTTPS_PROXY="http://${AUTH}$IP:$HTTP_PORT"
export ALL_PROXY="socks5://${AUTH}$IP:$SOCKS5_PORT"
export all_proxy="socks5://${AUTH}$IP:$SOCKS5_PORT"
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
      echo "[surge-tunnel] GNOME system proxy → $IP"
    else
      echo "[surge-tunnel] env vars set (no gsettings found — set GUI proxy manually)"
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
    echo "[surge-tunnel] macOS system proxy → $IP ($IFACE)"
    ;;

  *)
    echo "[surge-tunnel] env vars set"
    ;;
esac

echo "[surge-tunnel] Connected.  HTTP :$HTTP_PORT  SOCKS5 :$SOCKS5_PORT"
echo "[surge-tunnel] To disconnect: source disconnect.sh"
