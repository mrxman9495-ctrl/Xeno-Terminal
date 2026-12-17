package com.xeno.terminal

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Build
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

class MainActivity : Activity() {
    // PREMIUM LINUX HACKER EDITION theme: pure black + neon green + graphite, electric cyan accent
    private val navy = Color.parseColor("#000000")
    private val card = Color.parseColor("#101613")
    private val gold = Color.parseColor("#00FF41") // neon green (primary)
    private val cyan = Color.parseColor("#00E5FF") // electric cyan (accent)
    private val white = Color.parseColor("#E8FFF0")
    private val muted = Color.parseColor("#7A8B7F")
    private val green = Color.parseColor("#00FF41")
    private val graphite = Color.parseColor("#1A1F1C")

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var home: File
    private var cwd: File? = null
    private var username = "xeno"
    private var shell: Process? = null
    private var shellIn: BufferedWriter? = null
    private lateinit var output: TextView
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var prompt: TextView
    private val history = mutableListOf<String>()
    private var histIdx = -1
    private var ctrlActive = false
    private var altActive = false
    private var ctrlBtn: Button? = null
    private var altBtn: Button? = null
    private var suppressWatcher = false
    private var linuxMode = false
    private var linuxInstalling = false
    private var rootMode = false
    private var rootGranted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("xeno_terminal", Context.MODE_PRIVATE)
        home = File(filesDir, "home").apply { mkdirs() }
        cwd = home
        setupHome()
        if (prefs.contains("user")) showLogin() else showCreate()
    }

    private fun setupHome() {
        listOf("Documents", "Downloads", "Projects", "scripts").forEach { File(home, it).mkdirs() }
        val readme = File(home, "README.txt")
        if (!readme.exists()) readme.writeText(
            "XENO Terminal - XENO Technology\n\n" +
            "স্বাগতম! এটা নতুনদের জন্য সহজ terminal।\n" +
            "help লিখলে সব command দেখবে।\n" +
            "Tools button চাপলে এক tap-এ কাজ হবে।\n\n" +
            "Note: Android shell (toybox), full Linux distro না।\n")
        val hello = File(home, "scripts/hello.sh")
        if (!hello.exists()) { hello.writeText("#!/system/bin/sh\necho \"Hello from XENO Technology!\"\ndate\n"); hello.setExecutable(true) }
    }

    private fun bg(color: Int, radius: Float = 36f): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius; setStroke(2, Color.parseColor("#00FF4133")) }

    private fun glass(radius: Float = 36f): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#1C2420"), Color.parseColor("#0A0F0C"))).apply {
            cornerRadius = radius; setStroke(2, Color.parseColor("#00FF4155")) }

    private fun gradientBtn(text: String): Button = Button(this).apply {
        this.text = text; setTextColor(Color.BLACK); textSize = 16f; typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(gold, cyan)).apply { cornerRadius = 40f }
        layoutParams = LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(16) }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun authScreen(create: Boolean) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(navy)
            setPadding(dp(24), dp(36), dp(24), dp(24)); gravity = Gravity.CENTER_HORIZONTAL
        }
        root.addView(ImageView(this).apply {
            setImageResource(R.drawable.xeno_logo); layoutParams = LinearLayout.LayoutParams(dp(130), dp(130))
        })
        root.addView(TextView(this).apply {
            text = "XENO TERMINAL"; setTextColor(gold); textSize = 28f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "PREMIUM LINUX HACKER EDITION\n" + if (create) "নতুন account বানাও" else "আবার স্বাগতম, login করো"
            setTextColor(muted); textSize = 15f; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(20))
        })
        fun field(hint: String, pass: Boolean): EditText = EditText(this).apply {
            this.hint = hint; setHintTextColor(muted); setTextColor(white); textSize = 16f
            background = glass(); setPadding(dp(18), dp(14), dp(18), dp(14))
            if (pass) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        val userField = field("Username", false)
        val passField = field("Password", true)
        val msg = TextView(this).apply { setTextColor(Color.parseColor("#FF6B6B")); gravity = Gravity.CENTER }
        root.addView(userField); root.addView(passField); root.addView(msg)
        root.addView(gradientBtn(if (create) "Account বানাও" else "Login").apply {
            setOnClickListener {
                val u = userField.text.toString().trim(); val p = passField.text.toString()
                if (u.isEmpty() || p.length < 4) { msg.text = "Username দাও, password কমপক্ষে 4 অক্ষর"; return@setOnClickListener }
                if (create) {
                    val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
                    prefs.edit().putString("user", u).putString("salt", salt).putString("hash", hash(salt, p)).apply()
                    username = u; showTerminal()
                } else {
                    val ok = u == prefs.getString("user", "") && hash(prefs.getString("salt", "")!!, p) == prefs.getString("hash", "")
                    if (ok) { username = u; showTerminal() } else msg.text = "Username বা password ভুল"
                }
            }
        })
        root.addView(TextView(this).apply {
            text = "XENO TERMINAL • root@xeno:~# • সবার থেকে আলাদা"; setTextColor(muted); textSize = 12f; gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
        })
        root.alpha = 0f; root.translationY = dp(24).toFloat()
        setContentView(ScrollView(this).apply { setBackgroundColor(navy); addView(root) })
        root.animate().alpha(1f).translationY(0f).setDuration(550).start()
    }
    private fun showCreate() = authScreen(true)
    private fun showLogin() = authScreen(false)
    private fun hash(salt: String, p: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$p".toByteArray()).joinToString("") { "%02x".format(it) }

    private fun showTerminal() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(navy) }
        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(6))
        }
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.xeno_logo); layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        })
        header.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0)
            addView(TextView(this@MainActivity).apply { text = "XENO TERMINAL"; setTextColor(gold); textSize = 18f; typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(this@MainActivity).apply { text = "$username@xeno • PREMIUM LINUX HACKER EDITION"; setTextColor(cyan); textSize = 12f })
        })
        root.addView(header)

        // Dashboard cards: root / kernel / linux / arch / sessions / packages / tools
        val dash = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(10), dp(2), dp(10), dp(6)) }
        fun dashCard(title: String, value: String, action: () -> Unit) {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = glass(28f)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(150), -2).apply { rightMargin = dp(8) }
                addView(TextView(this@MainActivity).apply { text = title; setTextColor(cyan); textSize = 11f; typeface = Typeface.MONOSPACE })
                addView(TextView(this@MainActivity).apply { text = value; setTextColor(gold); textSize = 14f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(3), 0, 0) })
                setOnClickListener { action() }
            }
            dash.addView(c)
        }
        val suFound = RootManager.suPath() != null
        dashCard("👑 ROOT STATUS", if (rootGranted) "GRANTED" else if (suFound) "su FOUND" else "NO SU") { rootButton() }
        dashCard("🐧 KERNEL", System.getProperty("os.version") ?: "unknown") { diagnostics() }
        dashCard("💻 LINUX ENV", if (LinuxManager.isInstalled(this)) "Alpine READY" else "NOT INSTALLED") { linuxButton() }
        dashCard("🧬 ARCHITECTURE", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown") { diagnostics() }
        dashCard("🧩 SESSIONS", "Android/Linux/Root") { sessionsDialog() }
        dashCard("📦 PACKAGES", "apk • pip • npm") { linuxCmd("apk info 2>/dev/null | head -40; echo ---; apk info 2>/dev/null | wc -l") }
        dashCard("🛠️ ADVANCED TOOLS", "Installer") { installerDialog() }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(dash) })

        // Session tabs
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(10), 0, dp(10), dp(6)) }
        fun tab(label: String, action: () -> Unit) {
            tabs.addView(Button(this).apply {
                text = label; setTextColor(gold); textSize = 12f; isAllCaps = false; typeface = Typeface.MONOSPACE
                background = glass(22f)
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
                setOnClickListener { action() }
            })
        }
        tab("▸ Android") { linuxMode = false; rootMode = false; try { shell?.destroy() } catch (_: Exception) {}; updatePrompt(); startShell() }
        tab("🐧 Linux") { linuxButton() }
        tab("👑 Root") { rootButton() }
        tab("👑🐧 Root Linux") { rootLinuxButton() }
        root.addView(tabs)

        // Tool cards horizontal scroll
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(10), dp(4), dp(10), dp(8)) }
        fun tool(label: String, action: () -> Unit) {
            tools.addView(Button(this).apply {
                text = label; setTextColor(green); textSize = 13f; isAllCaps = false; typeface = Typeface.MONOSPACE
                background = glass(30f)
                layoutParams = LinearLayout.LayoutParams(-2, dp(44)).apply { rightMargin = dp(8) }
                setOnClickListener { action() }
            })
        }
        tool("📱 System") { runCmd("echo Model: $(getprop ro.product.model); echo Android: $(getprop ro.build.version.release); uname -a; date") }
        tool("💾 Storage") { runCmd("df -h /data; du -sh ~ 2>/dev/null; ls -la") }
        tool("🌐 Ping") { runCmd("ping -c 4 1.1.1.1") }
        tool("📡 IP") { runCmd("ip addr 2>/dev/null || ifconfig; echo ---; getprop dhcp.wlan0.ipaddress") }
        tool("📂 Files") { runCmd("ls -la") }
        tool("📁 New Folder") { runCmd("mkdir -p Projects/new-project && echo 'Folder তৈরি: Projects/new-project' && ls Projects") }
        tool("🐍 Python") { runCmd("which python3 python; python3 --version 2>&1; echo 'Python পেতে 🐧 Linux চাপো, তারপর: apk add python3'") }
        tool("🐧 Linux") { linuxButton() }
        tool("👑 Root") { rootButton() }
        tool("👑🐧 Root Linux") { rootLinuxButton() }
        tool("📦 Installer") { installerDialog() }
        tool("⬇️ Download") { downloadDialog() }
        tool("🔄 Update") { linuxCmd("apk update && apk upgrade") }
        tool("💾 Backup") { backupRestoreDialog() }
        tool("🩺 Diagnostics") { diagnostics() }
        tool("🧩 Sessions") { sessionsDialog() }
        tool("✈️ Telegram Bot") { printGuide() }
        tool("❓ Help") { printHelp() }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tools) })

        output = TextView(this).apply {
            setTextColor(green); textSize = 13.5f; typeface = Typeface.MONOSPACE
            setPadding(dp(14), dp(10), dp(14), dp(10)); setTextIsSelectable(true)
        }
        scroll = ScrollView(this).apply {
            background = glass(24f)
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(10), 0, dp(10), dp(8)) }
            addView(output)
        }
        root.addView(scroll)


        // Extra keys (Termux-style two rows) above input/keyboard
        fun keyBtn(label: String, action: () -> Unit): Button = Button(this).apply {
            text = label; setTextColor(green); textSize = 13f; isAllCaps = false
            typeface = Typeface.MONOSPACE
            background = glass(18f)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
            setOnClickListener { action() }
        }
        fun keyRow(vararg keys: Pair<String, () -> Unit>): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0)
            keys.forEach { (label, act) -> addView(keyBtn(label, act)) }
        }
        fun insertText(t: String) {
            val pos = input.selectionStart.coerceAtLeast(0)
            suppressWatcher = true
            input.text.insert(pos, t); input.setSelection(pos + t.length)
            suppressWatcher = false; input.requestFocus()
        }
        fun moveCursor(delta: Int) {
            val pos = (input.selectionStart + delta).coerceIn(0, input.text.length)
            input.setSelection(pos); input.requestFocus()
        }
        fun histMove(dir: Int) {
            if (history.isEmpty()) return
            histIdx = when {
                histIdx < 0 && dir < 0 -> history.size - 1
                histIdx < 0 -> return
                else -> (histIdx + dir).coerceIn(0, history.size - 1)
            }
            suppressWatcher = true
            input.setText(history[histIdx]); input.setSelection(input.text.length)
            suppressWatcher = false; input.requestFocus()
        }
        val row1 = keyRow(
            "ESC" to { suppressWatcher = true; input.setText(""); suppressWatcher = false; append("^C\n"); interruptShell() },
            "/" to { insertText("/") },
            "-" to { insertText("-") },
            "HOME" to { input.setSelection(0); input.requestFocus() },
            "↑" to { histMove(-1) },
            "END" to { input.setSelection(input.text.length); input.requestFocus() },
            "PGUP" to { scroll.post { scroll.smoothScrollBy(0, -scroll.height) } }
        )
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), dp(2))
        }
        row2.addView(keyBtn("TAB") { completeTab() })
        ctrlBtn = keyBtn("CTRL") { setCtrl(!ctrlActive) }
        altBtn = keyBtn("ALT") { setAlt(!altActive) }
        row2.addView(ctrlBtn); row2.addView(altBtn)
        row2.addView(keyBtn("←") { moveCursor(-1) })
        row2.addView(keyBtn("↓") { histMove(1) })
        row2.addView(keyBtn("→") { moveCursor(1) })
        row2.addView(keyBtn("PGDN") { scroll.post { scroll.smoothScrollBy(0, scroll.height) } })
        root.addView(row1); root.addView(row2)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(12))
        }
        prompt = TextView(this).apply { setTextColor(gold); textSize = 14f; typeface = Typeface.MONOSPACE; typeface = Typeface.DEFAULT_BOLD }
        updatePrompt()
        input = EditText(this).apply {
            hint = "command লেখো…"; setHintTextColor(muted); setTextColor(green); textSize = 15f
            typeface = Typeface.MONOSPACE; background = glass(30f); setPadding(dp(14), dp(10), dp(14), dp(10))
            imeOptions = EditorInfo.IME_ACTION_SEND; isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8); rightMargin = dp(8) }
            setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_SEND) { submit(); true } else false }
        }
        fun smallBtn(t: String, a: () -> Unit) = Button(this).apply {
            text = t; setTextColor(cyan); background = glass(30f); isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)); setOnClickListener { a() }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                if (suppressWatcher || c == 0 || s == null) return
                if (!ctrlActive && !altActive) return
                val ch = s[a + c - 1].lowercaseChar()
                suppressWatcher = true
                input.text.delete(a, a + c)
                suppressWatcher = false
                if (ctrlActive) { setCtrl(false); handleCtrl(ch) }
                else { setAlt(false); append("ALT+$ch\n"); sendShell("\u001B$ch") }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        inputRow.addView(prompt); inputRow.addView(input)
        inputRow.addView(smallBtn("▲") { if (history.isNotEmpty()) { histIdx = if (histIdx < 0) history.size - 1 else maxOf(0, histIdx - 1); input.setText(history[histIdx]); input.setSelection(input.text.length) } })
        inputRow.addView(smallBtn("▶") { submit() })
        root.addView(inputRow)
        // blinking terminal cursor
        val cursor = TextView(this).apply { text = "▌"; setTextColor(gold); textSize = 16f; typeface = Typeface.MONOSPACE }
        inputRow.addView(cursor, 1)
        android.os.Handler(mainLooper).post(object : Runnable {
            override fun run() { cursor.alpha = if (cursor.alpha > 0.5f) 0.1f else 1f; android.os.Handler(mainLooper).postDelayed(this, 530) }
        })
        root.alpha = 0f
        setContentView(root)
        root.animate().alpha(1f).setDuration(450).start()
        startShell()
        printBanner()
    }


    private fun setCtrl(on: Boolean) {
        ctrlActive = on
        ctrlBtn?.setTextColor(if (on) gold else white)
        if (on) append("[CTRL] পরের অক্ষর চাপো, যেমন c = বন্ধ\n")
    }
    private fun setAlt(on: Boolean) {
        altActive = on
        altBtn?.setTextColor(if (on) gold else white)
    }
    private fun handleCtrl(ch: Char) {
        when (ch) {
            'c' -> { append("^C\n"); interruptShell() }
            'a' -> input.setSelection(0)
            'e' -> input.setSelection(input.text.length)
            'l' -> { output.text = ""; printBanner() }
            'u' -> { suppressWatcher = true; input.setText(""); suppressWatcher = false }
            'd' -> { append("^D\n"); interruptShell() }
            else -> append("^${ch.uppercaseChar()}\n")
        }
        input.requestFocus()
    }
    private fun interruptShell() {
        try {
            val pidField = shell?.javaClass?.getDeclaredField("pid")?.apply { isAccessible = true }
            val pid = pidField?.getInt(shell) ?: -1
            if (pid > 0) {
                // SIGINT to shell process group children via kill command
                Runtime.getRuntime().exec(arrayOf("/system/bin/sh", "-c", "kill -INT -$pid 2>/dev/null; pkill -INT -P $pid 2>/dev/null"))
                append("[বন্ধ করা হইলো]\n")
            }
        } catch (_: Exception) {}
        // Restart shell to guarantee clean prompt after interrupt
        try { shell?.destroy() } catch (_: Exception) {}
        startShell()
        sendShell("cd '${cwd!!.absolutePath}'")
    }
    private fun completeTab() {
        val text = input.text.toString()
        val parts = text.split(" ")
        val last = parts.lastOrNull() ?: return
        if (last.isEmpty()) return
        val dir = cwd ?: home
        val matches = dir.listFiles()?.filter { it.name.startsWith(last) }?.map { if (it.isDirectory) it.name + "/" else it.name } ?: emptyList()
        val cmds = listOf("ls","cd","pwd","cat","echo","mkdir","touch","rm","cp","mv","date","whoami","clear","help","ping","df","du","sh")
            .filter { it.startsWith(last) }
        val all = if (parts.size == 1) (cmds + matches).distinct() else matches
        when {
            all.size == 1 -> {
                val completed = (parts.dropLast(1) + all[0]).joinToString(" ")
                suppressWatcher = true; input.setText(completed); input.setSelection(completed.length); suppressWatcher = false
            }
            all.isNotEmpty() -> append(all.joinToString("  ") + "\n")
            else -> append("[TAB] মিলে নাই: $last\n")
        }
        input.requestFocus()
    }

    private fun promptText() = when {
        linuxMode && rootMode -> "root@xeno-root-linux:~# "
        linuxMode -> "root@xeno-linux:~# "
        rootMode -> "root@xeno:~# "
        else -> "$username@xeno:~$ "
    }
    private fun updatePrompt() { if (::prompt.isInitialized) prompt.text = promptText() }

    private fun printBanner() {
        append("""
██╗  ██╗███████╗███╗   ██╗ ██████╗ 
╚██╗██╔╝██╔════╝████╗  ██║██╔═══██╗
 ╚███╔╝ █████╗  ██╔██╗ ██║██║   ██║
 ██╔██╗ ██╔══╝  ██║╚██╗██║██║   ██║
██╔╝ ██╗███████╗██║ ╚████║╚██████╔╝
╚═╝  ╚═╝╚══════╝╚═╝  ╚═══╝ ╚═════╝ 
   PREMIUM LINUX HACKER EDITION • XENO Technology
স্বাগতম $username! help লিখো, অথবা উপরের Tools চাপো।
Android ${Build.VERSION.RELEASE} • ${Build.MODEL}
""".trimIndent() + "\n")
    }

    private fun printHelp() {
        append("""
── XENO Help (বাংলা) ──
ls          ফাইল দেখো
cd folder   folder-এ ঢুকো (cd .. = পিছনে)
pwd         এখন কোথায় আছো
cat file    ফাইল পড়ো
echo text   লেখা দেখাও
mkdir name  নতুন folder
touch name  নতুন ফাইল
rm name     ফাইল মুছো
cp a b      copy করো
mv a b      move/নাম বদল
date        তারিখ-সময়
whoami      তোমার username
clear       screen পরিষ্কার
sh scripts/hello.sh   sample script চালাও
""".trimIndent() + "\n")
    }

    private fun printGuide() {
        append("""
── Telegram Bot Setup ──
1. Telegram-এ @BotFather খোলো
2. /newbot লিখে bot বানাও
3. Token পাবে, কাউকে দিও না
4. Bot-কে তোমার channel-এ admin করো
5. তারপর bot দিয়ে channel-এ post পাঠানো যাবে
""".trimIndent() + "\n")
    }

    private fun startShell() {
        try {
            val pb: ProcessBuilder
            if (linuxMode && rootMode) {
                // Real privileged PRoot: su runs proot, guest gets real root access
                val (cmd, env) = LinuxManager.launchCommand(this)
                val su = RootManager.suPath() ?: "/system/bin/su"
                val envStr = env.entries.joinToString(" ") { "${it.key}='${it.value}'" }
                val full = envStr + " " + cmd.joinToString(" ") { "'$it'" }
                pb = ProcessBuilder(su, "-c", full).directory(home).redirectErrorStream(true)
            } else if (linuxMode) {
                val (cmd, env) = LinuxManager.launchCommand(this)
                pb = ProcessBuilder(cmd).directory(home).redirectErrorStream(true)
                pb.environment().putAll(env)
            } else if (rootMode) {
                val su = RootManager.suPath() ?: "/system/bin/su"
                pb = ProcessBuilder(su).directory(home).redirectErrorStream(true)
                pb.environment()["HOME"] = home.absolutePath
                pb.environment()["TERM"] = "xterm"
            } else {
                pb = ProcessBuilder("/system/bin/sh").directory(cwd).redirectErrorStream(true)
                pb.environment()["HOME"] = home.absolutePath
                pb.environment()["USER"] = username
                pb.environment()["PATH"] = "/system/bin:/system/xbin:/vendor/bin"
                pb.environment()["TERM"] = "xterm"
            }
            shell = pb.start()
            shellIn = BufferedWriter(OutputStreamWriter(shell!!.outputStream))
            thread {
                try {
                    val reader = BufferedReader(InputStreamReader(shell!!.inputStream))
                    val buf = CharArray(2048)
                    while (true) {
                        val n = reader.read(buf); if (n <= 0) break
                        val s = String(buf, 0, n)
                        runOnUiThread { append(s) }
                    }
                } catch (_: Exception) {}
            }
        } catch (e: Exception) { append("Shell start হয়নি: ${e.message}\n") }
    }

    private fun append(s: String) {
        val color = when {
            s.contains("❌") || s.contains("Error:") || s.contains("হয়নি") || s.contains("পাওয়া যায় নাই") -> Color.parseColor("#FF3B30")
            s.contains("──") || s.contains("🐧") || s.contains("👑") || s.contains("ℹ️") || s.contains("🩺") -> cyan
            else -> green
        }
        val span = SpannableString(s)
        span.setSpan(ForegroundColorSpan(color), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        output.append(span)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun submit() {
        val cmd = input.text.toString().trim()
        input.setText("")
        if (cmd.isEmpty()) return
        history.add(cmd); histIdx = -1
        runCmd(cmd)
    }

    private fun runCmd(cmd: String) {
        append(promptText() + cmd + "\n")
        if (linuxMode) {
            if (cmd == "exit") { exitLinux(); return }
            if (cmd == "clear") { output.text = ""; return }
            sendShell(cmd); return
        }
        if (cmd == "linux") { linuxButton(); return }
        if (cmd == "root") { rootButton(); return }
        if (rootMode) {
            if (cmd == "exit") { exitRoot(); return }
            if (cmd == "clear") { output.text = ""; return }
            sendShell(cmd); return
        }
        when {
            cmd == "clear" -> { output.text = ""; printBanner(); return }
            cmd == "help" -> { printHelp(); return }
            cmd == "pwd" -> { append("${cwd!!.absolutePath}\n"); return }
            cmd == "whoami" -> { append("$username\n"); return }
            cmd == "exit" -> { append("বিদায় $username! 👋\n"); return }
            cmd.startsWith("cd ") || cmd == "cd" -> {
                val target = cmd.removePrefix("cd").trim().ifEmpty { "~" }
                val dest = when {
                    target == "~" -> home
                    target.startsWith("/") -> File(target)
                    target.startsWith("~/") -> File(home, target.drop(2))
                    else -> File(cwd, target)
                }.canonicalFile
                if (dest.isDirectory) { cwd = dest; sendShell("cd '${dest.absolutePath}'") }
                else append("cd: folder নাই: $target\n")
                return
            }
        }
        sendShell(cmd)
    }

    private fun sendShell(cmd: String) {
        try { shellIn?.apply { write(cmd + "\n"); flush() } }
        catch (e: Exception) { append("Error: ${e.message}\n"); startShell() }
    }

    private fun linuxButton() {
        if (linuxMode) { append("তুমি এখন Alpine Linux-এ আছো 🐧 exit লিখলে বের হবে।\n"); return }
        if (!LinuxManager.isArm64()) { append("Linux শুধু arm64 ফোনে চলবে।\n"); return }
        if (!LinuxManager.hasProot(this)) {
            append("PRoot binary এই build-এ নাই (jniLibs)। Linux চলবে না।\n"); return
        }
        if (!LinuxManager.isInstalled(this)) {
            if (linuxInstalling) { append("Install চলতেছে, অপেক্ষা করো…\n"); return }
            linuxInstalling = true
            append("🐧 Alpine Linux install শুরু…\n")
            thread {
                try { LinuxManager.install(this) { msg -> runOnUiThread { append(msg) } } }
                catch (e: Exception) { runOnUiThread { append("Install হয়নি: ${e.message}\n") } }
                linuxInstalling = false
            }
            return
        }
        enterLinux()
    }


    private fun enterLinux() {
        LinuxManager.ensureProfile(this)
        linuxMode = true
        try { shell?.destroy() } catch (_: Exception) {}
        append("🐧 Alpine Linux চালু হচ্ছে…\n")
        updatePrompt(); startShell()
        if (!prefs.getBoolean("linux_setup_done", false)) {
            prefs.edit().putBoolean("linux_setup_done", true).apply()
            append("প্রথম setup: bash, curl, wget, git install হচ্ছে (internet লাগবে)…\n")
            android.os.Handler(mainLooper).postDelayed({
                sendShell("apk add --no-cache bash curl wget git ca-certificates && echo 'Setup done ✅ bash লিখলে Bash shell'")
            }, 1500)
        }
    }

    private fun logError(msg: String) {
        try { File(filesDir, "error.log").appendText("${java.util.Date()} $msg\n") } catch (_: Exception) {}
    }

    private fun rootButton() {
        append(RootManager.detect(this).summary())
        if (rootMode && !linuxMode) { append("তুমি এখন root shell-এ আছো 👑 exit লিখলে বের হবে।\n"); return }
        append("su permission চাইতেছি… popup আসলে Allow করো।\n")
        thread {
            when (val r = RootManager.requestRoot()) {
                is RootManager.RootResult.Granted -> runOnUiThread {
                    rootGranted = true; rootMode = true; linuxMode = false
                    append("👑 Root পাওয়া গেছে (real): ${r.idOutput}\n")
                    try { shell?.destroy() } catch (_: Exception) {}
                    updatePrompt(); startShell()
                    sendShell("id; uname -a")
                }
                is RootManager.RootResult.Denied -> runOnUiThread {
                    logError("root denied: ${r.detail}")
                    append("❌ Root পাওয়া যায় নাই: ${r.detail}\nMagisk/KernelSU/APatch-এ এই app-কে allow করছো কিনা দেখো। Fake root দেওয়া হয় না।\n")
                }
                RootManager.RootResult.NoSu -> runOnUiThread {
                    append("❌ su binary নাই — এই ফোনে root করা নাই, অথবা root manager লুকানো।\n")
                }
            }
        }
    }

    private fun exitRoot() {
        rootMode = false
        try { shellIn?.apply { write("exit\n"); flush() } } catch (_: Exception) {}
        try { shell?.destroy() } catch (_: Exception) {}
        append("Root shell থেকে বের হইলা।\n")
        updatePrompt(); startShell()
    }

    private fun rootLinuxButton() {
        if (!LinuxManager.isInstalled(this)) { append("আগে 🐧 Linux install করো, তারপর Root Linux।\n"); linuxButton(); return }
        append("👑🐧 Root Linux: su দিয়ে PRoot চালু হবে (real privileged Linux)।\n")
        thread {
            when (val r = RootManager.requestRoot()) {
                is RootManager.RootResult.Granted -> runOnUiThread {
                    rootGranted = true; rootMode = true
                    append("👑 Root ঠিক আছে: ${r.idOutput}\n")
                    enterLinux()
                }
                is RootManager.RootResult.Denied -> runOnUiThread { append("❌ Root পাওয়া যায় নাই: ${r.detail}\n") }
                RootManager.RootResult.NoSu -> runOnUiThread { append("❌ su নাই, Root Linux চলবে না। সাধারণ 🐧 Linux ব্যবহার করো।\n") }
            }
        }
    }

    /** Run a command inside Alpine Linux, entering/installing it first if needed. */
    private fun linuxCmd(cmd: String) {
        if (!LinuxManager.isInstalled(this)) {
            append("আগে Linux install লাগবে।\n"); linuxButton(); return
        }
        if (!linuxMode) enterLinux()
        append(promptText() + cmd + "\n")
        android.os.Handler(mainLooper).postDelayed({ sendShell(cmd) }, if (prefs.getBoolean("linux_setup_done", false)) 800 else 2500)
    }

    private fun inputDialog(title: String, hint: String, ok: String, action: (String) -> Unit) {
        val field = EditText(this).apply {
            this.hint = hint; setTextColor(white); setHintTextColor(muted); typeface = Typeface.MONOSPACE
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(title).setView(field)
            .setPositiveButton(ok) { _, _ -> val v = field.text.toString().trim(); if (v.isNotEmpty()) action(v) }
            .setNegativeButton("বাতিল", null).show()
    }

    private fun installerDialog() {
        val items = arrayOf(
            "🐚 Bash", "🐍 Python + pip", "🟢 Node.js + npm", "🔀 Git",
            "🛠️ Build tools (gcc/make)", "🌐 curl + wget", "🔐 OpenSSH", "📟 tmux + htop",
            "📦 apk package (নিজে লেখো)", "🐍 pip install…", "🟢 npm install -g…",
            "🔀 git clone…", "📜 Custom script (URL)…", "ℹ️ apt / dpkg সম্পর্কে"
        )
        android.app.AlertDialog.Builder(this).setTitle("📦 Universal Tool Installer")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> linuxCmd("apk add --no-cache bash && bash --version | head -1")
                    1 -> linuxCmd("apk add --no-cache python3 py3-pip && python3 --version && pip3 --version")
                    2 -> linuxCmd("apk add --no-cache nodejs npm && node --version && npm --version")
                    3 -> linuxCmd("apk add --no-cache git && git --version")
                    4 -> linuxCmd("apk add --no-cache build-base && gcc --version | head -1")
                    5 -> linuxCmd("apk add --no-cache curl wget && curl --version | head -1")
                    6 -> linuxCmd("apk add --no-cache openssh-client && ssh -V")
                    7 -> linuxCmd("apk add --no-cache tmux htop && tmux -V")
                    8 -> inputDialog("apk package", "যেমন: ffmpeg neofetch", "Install") { v ->
                        if (v.matches(Regex("[A-Za-z0-9@._+\\- ]+"))) linuxCmd("apk add --no-cache $v")
                        else append("❌ Package নামে অদ্ভুত অক্ষর আছে।\n")
                    }
                    9 -> inputDialog("pip install", "যেমন: requests", "Install") { v ->
                        linuxCmd("apk add --no-cache python3 py3-pip >/dev/null 2>&1; pip3 install --break-system-packages $v")
                    }
                    10 -> inputDialog("npm install -g", "যেমন: yarn", "Install") { v ->
                        linuxCmd("apk add --no-cache nodejs npm >/dev/null 2>&1; npm install -g $v")
                    }
                    11 -> inputDialog("git clone", "https://github.com/user/repo.git", "Clone") { v ->
                        linuxCmd("apk add --no-cache git >/dev/null 2>&1; cd /root && git clone $v")
                    }
                    12 -> inputDialog("Custom script URL", "https://example.com/install.sh", "পরের ধাপ") { v ->
                        android.app.AlertDialog.Builder(this).setTitle("⚠️ সাবধান")
                            .setMessage("Custom script তোমার Linux environment-এ পুরা permission নিয়ে চলবে। বিশ্বাস না হইলে চালাইও না।\n\n$v")
                            .setPositiveButton("বুঝছি, চালাও") { _, _ ->
                                linuxCmd("apk add --no-cache curl >/dev/null 2>&1; curl -fsSL '$v' -o /tmp/xeno-install.sh && sh /tmp/xeno-install.sh")
                            }
                            .setNegativeButton("বাতিল", null).show()
                    }
                    13 -> append("ℹ️ Alpine Linux-এ আসল package manager apk (apt/dpkg Debian-এর)।\n" +
                        "সুবিধার জন্য apt shim আছে: apt install X = apk add X, apt update/upgrade/remove/search-ও চলে।\n" +
                        "Debian .deb সরাসরি Alpine-এ চলে না (musl vs glibc) — source থেকে build করো (Build tools) অথবা apk/pip/npm version নাও।\n")
                }
            }.show()
    }

    private fun downloadDialog() {
        val items = arrayOf("⬇️ URL থেকে download", "📂 Downloads দেখো")
        android.app.AlertDialog.Builder(this).setTitle("⬇️ Download Manager")
            .setItems(items) { _, i ->
                if (i == 0) inputDialog("Download URL", "https://example.com/file.zip", "Download") { v ->
                    linuxCmd("mkdir -p /root/Downloads && cd /root/Downloads && (wget '$v' || curl -LO '$v') && ls -lh")
                } else linuxCmd("ls -lh /root/Downloads 2>/dev/null; ls -lh ~/xeno-home/Downloads 2>/dev/null")
            }.show()
    }

    private fun backupRestoreDialog() {
        val items = arrayOf("💾 Backup নাও", "♻️ Restore করো (সবচেয়ে নতুন backup)", "🛠️ Repair (Linux আবার install)")
        android.app.AlertDialog.Builder(this).setTitle("Linux Environment")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> { append("💾 Backup হচ্ছে…\n"); thread {
                        try { LinuxManager.backup(this) { m -> runOnUiThread { append(m) } } }
                        catch (e: Exception) { logError("backup: ${e.message}"); runOnUiThread { append("❌ Backup হয়নি: ${e.message}\n") } }
                    } }
                    1 -> android.app.AlertDialog.Builder(this).setTitle("♻️ Restore?")
                        .setMessage("এখনকার Linux environment মুছে backup ফিরবে। নিশ্চিত?")
                        .setPositiveButton("Restore") { _, _ ->
                            if (linuxMode) exitLinux()
                            thread { try { LinuxManager.restore(this) { m -> runOnUiThread { append(m) } } }
                                catch (e: Exception) { runOnUiThread { append("❌ Restore হয়নি: ${e.message}\n") } } }
                        }.setNegativeButton("বাতিল", null).show()
                    2 -> android.app.AlertDialog.Builder(this).setTitle("🛠️ Repair?")
                        .setMessage("Linux rootfs মুছে নতুন Alpine install হবে। Install করা tool গুলা যাবে (আগে Backup নাও)।")
                        .setPositiveButton("Repair") { _, _ ->
                            if (linuxMode) exitLinux()
                            prefs.edit().putBoolean("linux_setup_done", false).apply()
                            thread { try { LinuxManager.install(this) { m -> runOnUiThread { append(m) } } }
                                catch (e: Exception) { runOnUiThread { append("❌ Repair হয়নি: ${e.message}\n") } } }
                        }.setNegativeButton("বাতিল", null).show()
                }
            }.show()
    }

    private fun diagnostics() {
        append(RootManager.detect(this).summary())
        append("Linux installed: ${LinuxManager.isInstalled(this)} | PRoot: ${LinuxManager.hasProot(this)} | arm64: ${LinuxManager.isArm64()}\n")
        append("Mode: ${promptText()} | Root granted এই session-এ: $rootGranted\n")
        val log = File(filesDir, "error.log")
        append("── Error log (শেষ 15 লাইন) ──\n")
        append(if (log.exists()) log.readLines().takeLast(15).joinToString("\n") + "\n" else "(খালি)\n")
        runCmd("df -h /data | tail -1; free -m 2>/dev/null | head -2; uptime")
    }

    private fun sessionsDialog() {
        val items = arrayOf(
            "📱 Android shell session", "🐧 Linux session", "👑 Root shell session",
            "👑🐧 Root Linux session", "🔁 Shell restart", "⚙️ Background process দেখো (ps)"
        )
        android.app.AlertDialog.Builder(this).setTitle("🧩 Session Manager — এখন: ${promptText()}")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> { linuxMode = false; rootMode = false; try { shell?.destroy() } catch (_: Exception) {}; updatePrompt(); startShell() }
                    1 -> linuxButton()
                    2 -> rootButton()
                    3 -> rootLinuxButton()
                    4 -> { try { shell?.destroy() } catch (_: Exception) {}; startShell(); append("Shell restart হইলো।\n") }
                    5 -> runCmd("ps -A 2>/dev/null | head -30; echo 'Background চালাতে: nohup command &  তারপর jobs/ps'")
                }
            }.show()
    }

    private fun exitLinux() {
        linuxMode = false; rootMode = false
        try { shellIn?.apply { write("exit\n"); flush() } } catch (_: Exception) {}
        try { shell?.destroy() } catch (_: Exception) {}
        append("Android shell-এ ফিরলা।\n")
        updatePrompt(); startShell()
    }

    override fun onDestroy() { try { shell?.destroy() } catch (_: Exception) {}; super.onDestroy() }
}
