#!/usr/bin/env sh
set -eu

project_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
sdk_root=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}

if [ -n "${FARM_GUARD_AAPT2:-}" ]; then
    aapt2=$FARM_GUARD_AAPT2
elif [ -n "$sdk_root" ] && [ -x "$sdk_root/build-tools/35.0.0/aapt2" ]; then
    aapt2="$sdk_root/build-tools/35.0.0/aapt2"
elif [ -n "$sdk_root" ]; then
    aapt2=
    for candidate in "$sdk_root"/build-tools/*/aapt2; do
        if [ -x "$candidate" ]; then
            aapt2=$candidate
        fi
    done
    if [ -z "$aapt2" ]; then
        echo "未找到 Android SDK 中的 aapt2" >&2
        exit 1
    fi
else
    echo "请先设置 ANDROID_SDK_ROOT 或 ANDROID_HOME" >&2
    exit 1
fi

if [ ! -x "$aapt2" ]; then
    echo "aapt2 不可执行: $aapt2" >&2
    exit 1
fi

cd "$project_dir"
if [ "${FARM_HOME_ONLINE:-0}" = "1" ]; then
    exec gradle --console=plain \
        -Pandroid.aapt2FromMavenOverride="$aapt2" \
        "$@"
else
    exec gradle --offline --console=plain \
        -Pandroid.aapt2FromMavenOverride="$aapt2" \
        "$@"
fi
