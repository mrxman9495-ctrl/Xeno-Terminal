# XENO Terminal

Beginner-friendly Android terminal by **XENO Technology** — সবার থেকে আলাদা।

## Features
- First-run username/password account (SHA-256 + salt, stored locally only, no server), login every launch
- Premium dark navy / gold / cyan UI, XENO logo, ASCII X welcome banner, `username@xeno:~$` prompt
- Real shell: `/system/bin/sh` (Android toybox) — ls, cd, pwd, cat, echo, mkdir, touch, rm, cp, mv, date, whoami, uname, env, clear, help
- One-tap tool cards: System info, Storage, Ping 1.1.1.1, IP info, Files, New Folder, Python check, Telegram bot setup guide, Bangla Help
- Command history (▲ button), home folders (Documents/Downloads/Projects/scripts) + README.txt + scripts/hello.sh auto-created

## সৎ কথা / Honest note
এটা Android shell (toybox), full Linux distro বা Python না। Full Linux পেতে proot rootfs লাগবে, যেটা বড় download — future version-এ আসতে পারে।

This is the Android shell (toybox), not a full Linux distro/Python. Full Linux would need a proot rootfs (large download) — planned for a future version.

## Build
GitHub Actions builds debug APK on push to main. minSdk 26, targetSdk 34, package `com.xeno.terminal`.

## v1.1 Extra Keys
Keyboard-এর উপরে দুই row shortcut keys:
- Row 1: ESC / - HOME ↑ END PGUP
- Row 2: TAB CTRL ALT ← ↓ → PGDN
CTRL চাপলে sticky হয়, তারপর c চাপলে চলমান command বন্ধ (Ctrl+C), a/e/l/u-ও কাজ করে।
TAB ফাইল/command complete করে, ↑↓ history, PGUP/PGDN scroll।

## v2.0 Linux (Alpine + PRoot) — branch linux-v2
- 🐧 Linux button: first tap downloads Alpine minirootfs 3.24.4 aarch64 (~4 MB)
  from dl-cdn.alpinelinux.org, verifies sha256, extracts in app files.
  Second tap opens Alpine shell (`apk add python3` works).
- PRoot + loader built from source in CI (termux/proot, GPL-2.0; talloc LGPL),
  shipped as jniLibs `libproot.so`/`libproot-loader.so` so they land in
  nativeLibraryDir — the only execve-allowed location under Android W^X
  (targetSdk 34 kept; no targetSdk 28 downgrade). PROOT_LOADER env points there.
- arm64 only. Not yet device-tested.
