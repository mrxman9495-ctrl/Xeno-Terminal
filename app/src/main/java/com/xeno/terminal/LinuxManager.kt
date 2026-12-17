package com.xeno.terminal

import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Alpine Linux (musl) inside XENO Terminal via PRoot.
 *
 * How execution works on Android 10+ (W^X): binaries in app data dir cannot be
 * execve()'d when targetSdk >= 29. The only executable location is
 * nativeLibraryDir, populated by the installer from jniLibs lib*.so files.
 * So PRoot and its loader ship as libproot.so / libproot-loader.so, and
 * PROOT_LOADER points at the loader in nativeLibraryDir. PRoot then uses that
 * loader to start guest binaries from the rootfs in app data.
 */
object LinuxManager {
    const val ALPINE_VERSION = "3.24.4"
    private const val BASE = "https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/aarch64"
    private const val TARBALL = "alpine-minirootfs-$ALPINE_VERSION-aarch64.tar.gz"

    fun rootfs(ctx: Context) = File(ctx.filesDir, "linux/alpine")
    fun isInstalled(ctx: Context) = File(rootfs(ctx), "bin/sh").exists()
    fun prootBin(ctx: Context) = File(ctx.applicationInfo.nativeLibraryDir, "libproot.so")
    fun loaderBin(ctx: Context) = File(ctx.applicationInfo.nativeLibraryDir, "libproot-loader.so")
    fun hasProot(ctx: Context) = prootBin(ctx).exists() && loaderBin(ctx).exists()
    fun isArm64() = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }

    /** Download + verify sha256 + extract Alpine minirootfs (~4 MB). Blocking; call off UI thread. */
    fun install(ctx: Context, log: (String) -> Unit) {
        check(isArm64()) { "শুধু arm64 ফোনে চলবে" }
        val dir = File(ctx.filesDir, "linux").apply { mkdirs() }
        val tar = File(dir, TARBALL)
        log("Alpine $ALPINE_VERSION download হচ্ছে (~4 MB)…\n")
        download("$BASE/$TARBALL", tar) { pct -> log("\rDownload: $pct%") }
        log("\nChecksum যাচাই হচ্ছে…\n")
        val expected = URL("$BASE/$TARBALL.sha256").readText().trim().split(Regex("\\s+")).first()
        val actual = sha256(tar)
        check(actual.equals(expected, true)) { "Checksum মিলে নাই! আবার try করো।" }
        log("Checksum ঠিক আছে ✅ Extract হচ্ছে…\n")
        val dest = rootfs(ctx)
        if (dest.exists()) dest.deleteRecursively()
        dest.mkdirs()
        extractTarGz(tar, dest)
        tar.delete()
        // DNS + apk repos + profile so `apk add python3` works first try
        File(dest, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        File(dest, "etc/apk/repositories").writeText(
            "https://dl-cdn.alpinelinux.org/alpine/v3.24/main\n" +
            "https://dl-cdn.alpinelinux.org/alpine/v3.24/community\n")
        File(dest, "root/.profile").writeText(
            "export PS1='\\u@xeno-linux:\\w\\$ '\nexport HOME=/root\nexport TERM=xterm\n" +
            "echo '🐧 Alpine Linux — XENO Technology'\n" +
            "echo 'Python: apk add python3   |   বের হতে: exit'\n")
        log("Linux install হয়ে গেছে ✅ '🐧 Linux' আবার চাপো।\n")
    }

    /** Command + env to start Alpine shell under PRoot. */
    fun launchCommand(ctx: Context): Pair<List<String>, Map<String, String>> {
        val root = rootfs(ctx)
        val tmp = File(ctx.filesDir, "linux/tmp").apply { mkdirs() }
        val cmd = listOf(
            prootBin(ctx).absolutePath,
            "-0",                       // fake root (uid 0) inside guest
            "-r", root.absolutePath,
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-b", "${ctx.filesDir.absolutePath}/home:/root/xeno-home",
            "-w", "/root",
            "/bin/sh", "-l"
        )
        val env = mapOf(
            "PROOT_LOADER" to loaderBin(ctx).absolutePath,
            "PROOT_TMP_DIR" to tmp.absolutePath,
            "HOME" to "/root", "USER" to "root", "TERM" to "xterm",
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        )
        return cmd to env
    }

    private fun download(url: String, out: File, progress: (Int) -> Unit) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 20000; conn.readTimeout = 60000
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            FileOutputStream(out).use { output ->
                val buf = ByteArray(64 * 1024); var done = 0L; var last = -1
                while (true) {
                    val n = input.read(buf); if (n <= 0) break
                    output.write(buf, 0, n); done += n
                    if (total > 0) { val pct = (done * 100 / total).toInt()
                        if (pct != last) { last = pct; progress(pct) } }
                }
            }
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val b = ByteArray(64 * 1024)
            while (true) { val n = s.read(b); if (n <= 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Minimal ustar extractor: files, dirs, symlinks, hardlinks, modes. Path-traversal safe. */
    private fun extractTarGz(tarGz: File, dest: File) {
        val destCanon = dest.canonicalFile
        GZIPInputStream(tarGz.inputStream().buffered()).use { gz ->
            val header = ByteArray(512)
            var longName: String? = null
            while (true) {
                if (!readFully(gz, header)) break
                if (header.all { it == 0.toByte() }) break
                fun str(off: Int, len: Int) = String(header, off, len, Charsets.UTF_8)
                    .trim('\u0000', ' ')
                fun oct(off: Int, len: Int) = str(off, len).ifEmpty { "0" }.toLongOrNull(8) ?: 0L
                var name = str(0, 100)
                val prefix = str(345, 155)
                if (prefix.isNotEmpty()) name = "$prefix/$name"
                if (longName != null) { name = longName!!; longName = null }
                val size = oct(124, 12)
                val mode = oct(100, 8).toInt()
                val type = header[156].toInt().toChar()
                val link = str(157, 100)
                val blocks = ((size + 511) / 512).toInt()
                when (type) {
                    'L' -> { // GNU long name
                        val data = ByteArray(size.toInt()); readFully(gz, data)
                        longName = String(data, Charsets.UTF_8).trim('\u0000')
                        skip(gz, blocks * 512L - size)
                    }
                    '5' -> { safeFile(destCanon, name).mkdirs(); skip(gz, blocks * 512L) }
                    '2' -> { // symlink
                        val f = safeFile(destCanon, name); f.parentFile?.mkdirs()
                        if (f.exists() || Files.isSymbolicLink(f.toPath())) f.delete()
                        try { Files.createSymbolicLink(f.toPath(), File(link).toPath()) } catch (_: Exception) {}
                        skip(gz, blocks * 512L)
                    }
                    '1' -> { // hardlink: copy target if present
                        val f = safeFile(destCanon, name); f.parentFile?.mkdirs()
                        val src = safeFile(destCanon, link)
                        if (src.exists()) src.copyTo(f, overwrite = true)
                        skip(gz, blocks * 512L)
                    }
                    '0', '\u0000' -> {
                        val f = safeFile(destCanon, name); f.parentFile?.mkdirs()
                        FileOutputStream(f).use { out ->
                            var remain = size; val buf = ByteArray(64 * 1024)
                            while (remain > 0) {
                                val n = gz.read(buf, 0, minOf(buf.size.toLong(), remain).toInt())
                                if (n <= 0) break
                                out.write(buf, 0, n); remain -= n
                            }
                        }
                        skip(gz, blocks * 512L - size)
                        if (mode and 0b001001001 != 0) f.setExecutable(true, false)
                        f.setReadable(true, false); f.setWritable(true, true)
                    }
                    else -> skip(gz, blocks * 512L) // pax headers etc.
                }
            }
        }
    }

    private fun safeFile(dest: File, name: String): File {
        val f = File(dest, name).canonicalFile
        require(f.path.startsWith(dest.path)) { "খারাপ path: $name" }
        return f
    }
    private fun readFully(s: java.io.InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) { val n = s.read(buf, off, buf.size - off)
            if (n <= 0) return off > 0; off += n }
        return true
    }
    private fun skip(s: java.io.InputStream, bytes: Long) {
        var remain = bytes; val buf = ByteArray(8192)
        while (remain > 0) { val n = s.read(buf, 0, minOf(buf.size.toLong(), remain).toInt())
            if (n <= 0) break; remain -= n }
    }
}
