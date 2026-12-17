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

## v3.0 ULTIMATE ROOT EDITION — branch root-edition
- 👑 Root: real detection (su paths, Magisk/KernelSU/APatch indicators,
  manager packages), kernel version/features (/proc/version, filesystems,
  namespaces, cgroups, seccomp, SELinux). `su -c id` authorization — root
  only reported when uid=0 actually returns. Never fake root.
- 👑 Root shell session (interactive su) and 👑🐧 Root Linux (su runs PRoot,
  privileged Alpine). exit returns to Android shell.
- 📦 Universal Installer: one-tap Bash/Python+pip/Node+npm/Git/build-base/
  curl/wget/OpenSSH/tmux, custom apk package, pip install, npm install -g,
  git clone, custom script URL with permission warning dialog. Dependencies
  auto-resolved by apk/pip/npm. apt shim maps apt install/update/upgrade/
  remove/search to apk (Alpine's real manager; Debian .deb does not run on
  musl — build from source or use apk/pip/npm versions).
- First Linux launch auto-installs bash/curl/wget/git.
- ⬇️ Download manager (wget/curl to /root/Downloads), 🔄 apk update/upgrade,
  💾 Backup/Restore of whole rootfs (tar.gz in home/), 🛠️ Repair (reinstall),
  🩺 Diagnostics (root/kernel/Linux status + error log), 🧩 Session manager
  (Android/Linux/Root/Root-Linux sessions, restart, background ps).
- No hacking/cheat tools preinstalled; general Linux tools only.
- versionName 3.0, versionCode 4, package com.xeno.terminal, arm64.
  Device root test required on user's rooted phone (KernelSU) — not verified here.

## v4.0 PREMIUM LINUX HACKER EDITION
Pure black + neon green + graphite theme, electric cyan accent, glass panels, new X/cursor/circuit emblem, dashboard (root/kernel/Linux/arch/sessions/packages/tools), session tabs, blinking cursor, colored terminal output. UI/branding only — all v3.0 root/Linux/installer features preserved.

## v5.0 Realistic Professional Terminal
Fullscreen pure-black monospace terminal. No dashboard, cards, banner or emoji.
Prompt `username@android:~$`, direct typing, Enter executes in the real shell.
Sessions: Android sh / Alpine Linux (PRoot) / root su / root Linux, via typed
commands (`linux`, `root`, `rootlinux`) or the minimal [menu]. Font size A-/A+,
themes green/white/cyan/amber. Tools are installed inside Alpine with apk;
nothing beyond bash/curl/wget/git first-setup is claimed preinstalled.
