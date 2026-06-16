# Capture our own dir BEFORE including the engine makefile — ndk-build's
# $(call my-dir) would otherwise return the engine's path after the include.
MY_PATH := $(call my-dir)

# Builds the bundled tun2socks engine; defines the shared module 'hev-socks5-tunnel'
# (libhev-socks5-tunnel.so) exporting hev_socks5_tunnel_main_from_str / _quit.
include $(MY_PATH)/../cpp/hev-socks5-tunnel/Android.mk

# Our thin JNI wrapper -> libtproxy.so, linked against the engine.
LOCAL_PATH := $(MY_PATH)
include $(CLEAR_VARS)
LOCAL_MODULE         := tproxy
LOCAL_SRC_FILES      := tproxy.c
LOCAL_C_INCLUDES     := $(MY_PATH)/../cpp/hev-socks5-tunnel/include
LOCAL_SHARED_LIBRARIES := hev-socks5-tunnel
LOCAL_LDLIBS         := -llog
include $(BUILD_SHARED_LIBRARY)
