#!/usr/bin/env bash
# Surge Tunnel — Proxy Disconnect
# Usage: source disconnect.sh

unset http_proxy https_proxy HTTP_PROXY HTTPS_PROXY ALL_PROXY all_proxy no_proxy NO_PROXY

case "$(uname -s)" in

  Linux)
    if command -v gsettings &>/dev/null; then
      gsettings set org.gnome.system.proxy mode 'none'
      echo "[surge-tunnel] GNOME system proxy cleared"
    fi
    ;;

  Darwin)
    IFACE="$(networksetup -listallnetworkservices 2>/dev/null | grep -i wi-fi | head -1)"
    IFACE="${IFACE:-Wi-Fi}"
    networksetup -setwebproxystate           "$IFACE" off
    networksetup -setsecurewebproxystate     "$IFACE" off
    networksetup -setsocksfirewallproxystate "$IFACE" off
    echo "[surge-tunnel] macOS system proxy cleared ($IFACE)"
    ;;

esac

echo "[surge-tunnel] Disconnected."
