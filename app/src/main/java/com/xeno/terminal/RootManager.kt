package com.xeno.terminal

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Real root detection for XENO TERMINAL ULTIMATE ROOT EDITION.
 * Never fakes root: [requestRoot] actually runs `su -c id` and only reports
 * success when the output contains uid=0. Detection of Magisk / KernelSU /
 * APatch is indicator-based (paths + manager packages) and labelled as such.
 */
object RootManager {
    private val suPaths = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
        "/data/adb/magisk/su", "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su",
        "/vendor/bin/su", "/odm/bin/su"
    )

    fun suPath(): String? = suPaths.firstOrNull { File(it).exists() }
        ?: try {
            val p = Runtime.getRuntime().exec(arrayOf("/system/bin/sh", "-c", "command -v su"))
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(3, TimeUnit.SECONDS)
            out.lines().firstOrNull()?.takeIf { it.isNotEmpty() && File(it).exists() }
        } catch (_: Exception) { null }

    private fun pkgInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    data class RootInfo(
        val su: String?,
        val magisk: Boolean, val kernelSu: Boolean, val apatch: Boolean,
        val kernel: String, val features: List<String>
    ) {
        fun summary(): String = buildString {
            append("── Root Detection (real check, fake না) ──\n")
            append("su binary: ${su ?: "পাওয়া যায় নাই"}\n")
            append("Magisk: ${if (magisk) "indicator পাওয়া গেছে" else "না"}\n")
            append("KernelSU: ${if (kernelSu) "indicator পাওয়া গেছে" else "না"}\n")
            append("APatch: ${if (apatch) "indicator পাওয়া গেছে" else "না"}\n")
            append("Kernel: $kernel\n")
            features.forEach { append("• $it\n") }
            append("Root সত্যি পেতে 👑 Root চাপো — su permission popup আসবে।\n")
        }
    }

    fun detect(ctx: Context): RootInfo {
        val magisk = File("/data/adb/magisk").exists() || File("/sbin/.magisk").exists() ||
            pkgInstalled(ctx, "com.topjohnwu.magisk")
        val ksu = File("/data/adb/ksu").exists() || File("/data/adb/ksud").exists() ||
            pkgInstalled(ctx, "me.weishu.kernelsu")
        val apatch = File("/data/adb/ap").exists() || File("/data/adb/apatch").exists() ||
            pkgInstalled(ctx, "me.bmax.apatch")
        val kernel = try { File("/proc/version").readText().trim() }
            catch (_: Exception) { System.getProperty("os.version") ?: "unknown" }
        val feats = mutableListOf<String>()
        try {
            val fs = File("/proc/filesystems").readText()
            feats.add("Filesystems: " + listOf("ext4", "f2fs", "overlay", "tmpfs")
                .filter { fs.contains(it) }.joinToString(", ").ifEmpty { "basic" })
        } catch (_: Exception) {}
        if (File("/proc/self/ns").exists()) feats.add("Namespaces: আছে (mount/net/pid আলাদা করা যায়)")
        if (File("/sys/fs/cgroup").exists() || File("/proc/cgroups").exists())
            feats.add("Cgroups: আছে")
        try {
            val st = File("/proc/self/status").readText()
            val sec = st.lines().firstOrNull { it.startsWith("Seccomp:") }?.substringAfter(":")?.trim()
            feats.add("Seccomp mode: ${sec ?: "?"} (0=off, 2=filter)")
        } catch (_: Exception) {}
        try {
            val en = File("/sys/fs/selinux/enforce").readText().trim()
            feats.add("SELinux: ${if (en == "1") "Enforcing" else "Permissive"}")
        } catch (_: Exception) { feats.add("SELinux: status পড়া যায় নাই") }
        feats.add("ABI: ${android.os.Build.SUPPORTED_ABIS.joinToString(", ")}")
        return RootInfo(suPath(), magisk, ksu, apatch, kernel, feats)
    }

    sealed class RootResult {
        data class Granted(val idOutput: String) : RootResult()
        data class Denied(val detail: String) : RootResult()
        object NoSu : RootResult()
    }

    /** Runs `su -c id` for real. Blocking (popup wait) — call off UI thread. */
    fun requestRoot(): RootResult {
        val su = suPath() ?: return RootResult.NoSu
        return try {
            val p = ProcessBuilder(su, "-c", "id").redirectErrorStream(true).start()
            val out = StringBuilder()
            val t = Thread { try { out.append(p.inputStream.bufferedReader().readText()) } catch (_: Exception) {} }
            t.start()
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly(); return RootResult.Denied("timeout — permission popup-এ সাড়া পাই নাই")
            }
            t.join(2000)
            val text = out.toString().trim()
            if (text.contains("uid=0")) RootResult.Granted(text)
            else RootResult.Denied(text.ifEmpty { "exit code ${p.exitValue()}" })
        } catch (e: Exception) { RootResult.Denied(e.message ?: "error") }
    }
}
