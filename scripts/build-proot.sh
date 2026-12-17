#!/bin/bash
# Build PRoot + loader for Android arm64 from source (GPL-2.0, termux/proot fork).
# Output: app/src/main/jniLibs/arm64-v8a/libproot.so + libproot-loader.so
# They ship as lib*.so so the installer extracts them to nativeLibraryDir,
# the only location Android 10+ (W^X, targetSdk>=29) allows execve() from.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$ROOT/.proot-build"; mkdir -p "$WORK"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || { echo "NDK not found"; exit 1; }
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
CC="$BIN/aarch64-linux-android26-clang"
export AR="$BIN/llvm-ar" RANLIB="$BIN/llvm-ranlib" STRIP="$BIN/llvm-strip"
export OBJCOPY="$BIN/llvm-objcopy" OBJDUMP="$BIN/llvm-objdump"

# --- talloc (LGPL-3.0+, Samba) single-file static build ---
TALLOC_VERSION=2.4.2
if [ ! -f "$WORK/talloc/talloc.c" ]; then
  mkdir -p "$WORK/talloc"
  curl -fsSL "https://download.samba.org/pub/talloc/talloc-${TALLOC_VERSION}.tar.gz" -o "$WORK/talloc.tgz"
  tar xzf "$WORK/talloc.tgz" -C "$WORK"
  cp "$WORK/talloc-${TALLOC_VERSION}/talloc.c" "$WORK/talloc-${TALLOC_VERSION}/talloc.h" "$WORK/talloc/"
fi
cat > "$WORK/talloc/replace.h" <<'EOF'
#ifndef REPLACE_H
#define REPLACE_H
#include <stdio.h>
#include <stdlib.h>
#include <stdarg.h>
#include <stdint.h>
#include <string.h>
#include <stdbool.h>
#include <errno.h>
#include <unistd.h>
#include <sys/types.h>
#include <sys/auxv.h>
#define TALLOC_BUILD_VERSION_MAJOR 2
#define TALLOC_BUILD_VERSION_MINOR 4
#define TALLOC_BUILD_VERSION_RELEASE 2
#define HAVE_SYS_AUXV_H 1
#define HAVE_INTPTR_T 1
#define HAVE_VA_COPY 1
#define VALGRIND_MAKE_MEM_UNDEFINED(p,n) do{(void)(p);(void)(n);}while(0)
#define VALGRIND_MAKE_MEM_DEFINED(p,n) do{(void)(p);(void)(n);}while(0)
#define VALGRIND_MAKE_MEM_NOACCESS(p,n) do{(void)(p);(void)(n);}while(0)
#ifndef ZERO_STRUCT
#define ZERO_STRUCT(x) memset((char*)&(x),0,sizeof(x))
#endif
#ifndef discard_const
#define discard_const(ptr) ((void*)((uintptr_t)(ptr)))
#endif
#ifndef MIN
#define MIN(a,b) ((a)<(b)?(a):(b))
#endif
#ifndef MAX
#define MAX(a,b) ((a)>(b)?(a):(b))
#endif
#define HAVE_CONSTRUCTOR_ATTRIBUTE 1
#endif
EOF
"$CC" -c "$WORK/talloc/talloc.c" -o "$WORK/talloc.o" -I"$WORK/talloc" \
  -fPIC -O2 -std=gnu99 -DHAVE_STDARG_H=1 -DHAVE_VA_COPY=1 -DHAVE_UNISTD_H=1 -DHAVE_INTPTR_T=1
"$AR" rcs "$WORK/libtalloc.a" "$WORK/talloc.o"; "$RANLIB" "$WORK/libtalloc.a"

# --- proot (GPL-2.0) ---
if [ ! -d "$WORK/proot/src" ]; then
  git clone --depth 1 https://github.com/termux/proot "$WORK/proot"
fi
# fix missing include in termux fork (newer clang = error)
grep -q '#include <string.h>' "$WORK/proot/src/extension/ashmem_memfd/ashmem_memfd.c" ||   sed -i '1i #include <string.h>' "$WORK/proot/src/extension/ashmem_memfd/ashmem_memfd.c"
cd "$WORK/proot/src"
make clean >/dev/null 2>&1 || true
make CC="$CC" STRIP="$STRIP" OBJCOPY="$OBJCOPY" OBJDUMP="$OBJDUMP" \
  CPPFLAGS="-D_FILE_OFFSET_BITS=64 -D_GNU_SOURCE -I. -DARG_MAX=131072 -I$WORK/talloc" \
  CFLAGS="-O2 -Wall -fPIE" \
  LDFLAGS="-Wl,-z,noexecstack -Wl,-z,max-page-size=16384 -pie -L$WORK -ltalloc" \
  -j"$(nproc)"
test -f proot; test -f loader/loader
"$STRIP" proot loader/loader || true
"$OBJDUMP" -a proot | grep -q aarch64
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"; mkdir -p "$OUT"
install -m 0755 proot "$OUT/libproot.so"
install -m 0755 loader/loader "$OUT/libproot-loader.so"
cp "$WORK/proot/COPYING" "$ROOT/PROOT-LICENSE.txt" 2>/dev/null || true
ls -la "$OUT"
