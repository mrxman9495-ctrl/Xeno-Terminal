package com.xeno.terminal

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val navy = Color.parseColor("#070B18")
    private val card = Color.parseColor("#111A33")
    private val gold = Color.parseColor("#F5C542")
    private val cyan = Color.parseColor("#00D4FF")
    private val white = Color.WHITE
    private val muted = Color.parseColor("#9FB3D9")
    private val green = Color.parseColor("#3DFF88")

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
        GradientDrawable().apply { setColor(color); cornerRadius = radius; setStroke(2, Color.parseColor("#24365E")) }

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
            text = if (create) "নতুন account বানাও" else "আবার স্বাগতম, login করো"
            setTextColor(muted); textSize = 15f; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(20))
        })
        fun field(hint: String, pass: Boolean): EditText = EditText(this).apply {
            this.hint = hint; setHintTextColor(muted); setTextColor(white); textSize = 16f
            background = bg(card); setPadding(dp(18), dp(14), dp(18), dp(14))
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
            text = "XENO Technology • সবার থেকে আলাদা"; setTextColor(muted); textSize = 12f; gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
        })
        setContentView(ScrollView(this).apply { setBackgroundColor(navy); addView(root) })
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
            addView(TextView(this@MainActivity).apply { text = "$username@xeno • XENO Technology"; setTextColor(cyan); textSize = 12f })
        })
        root.addView(header)

        // Tool cards horizontal scroll
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(10), dp(4), dp(10), dp(8)) }
        fun tool(label: String, action: () -> Unit) {
            tools.addView(Button(this).apply {
                text = label; setTextColor(white); textSize = 13f; isAllCaps = false
                background = bg(card, 30f)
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
        tool("🐍 Python") { runCmd("which python3 python; python3 --version 2>&1; echo 'Python full Linux version-এ আসবে'") }
        tool("✈️ Telegram Bot") { printGuide() }
        tool("❓ Help") { printHelp() }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tools) })

        output = TextView(this).apply {
            setTextColor(green); textSize = 13.5f; typeface = Typeface.MONOSPACE
            setPadding(dp(14), dp(10), dp(14), dp(10)); setTextIsSelectable(true)
        }
        scroll = ScrollView(this).apply {
            background = bg(Color.parseColor("#0A1020"), 24f)
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(10), 0, dp(10), dp(8)) }
            addView(output)
        }
        root.addView(scroll)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(12))
        }
        prompt = TextView(this).apply { setTextColor(gold); textSize = 14f; typeface = Typeface.MONOSPACE; typeface = Typeface.DEFAULT_BOLD }
        updatePrompt()
        input = EditText(this).apply {
            hint = "command লেখো…"; setHintTextColor(muted); setTextColor(white); textSize = 15f
            typeface = Typeface.MONOSPACE; background = bg(card, 30f); setPadding(dp(14), dp(10), dp(14), dp(10))
            imeOptions = EditorInfo.IME_ACTION_SEND; isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8); rightMargin = dp(8) }
            setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_SEND) { submit(); true } else false }
        }
        fun smallBtn(t: String, a: () -> Unit) = Button(this).apply {
            text = t; setTextColor(cyan); background = bg(card, 30f); isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)); setOnClickListener { a() }
        }
        inputRow.addView(prompt); inputRow.addView(input)
        inputRow.addView(smallBtn("▲") { if (history.isNotEmpty()) { histIdx = if (histIdx < 0) history.size - 1 else maxOf(0, histIdx - 1); input.setText(history[histIdx]); input.setSelection(input.text.length) } })
        inputRow.addView(smallBtn("▶") { submit() })
        root.addView(inputRow)
        setContentView(root)
        startShell()
        printBanner()
    }

    private fun updatePrompt() { if (::prompt.isInitialized) prompt.text = "$username@xeno:~$ " }

    private fun printBanner() {
        append("""
██╗  ██╗███████╗███╗   ██╗ ██████╗ 
╚██╗██╔╝██╔════╝████╗  ██║██╔═══██╗
 ╚███╔╝ █████╗  ██╔██╗ ██║██║   ██║
 ██╔██╗ ██╔══╝  ██║╚██╗██║██║   ██║
██╔╝ ██╗███████╗██║ ╚████║╚██████╔╝
╚═╝  ╚═╝╚══════╝╚═╝  ╚═══╝ ╚═════╝ 
   T E R M I N A L  •  XENO Technology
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
            val pb = ProcessBuilder("/system/bin/sh").directory(cwd).redirectErrorStream(true)
            pb.environment()["HOME"] = home.absolutePath
            pb.environment()["USER"] = username
            pb.environment()["PATH"] = "/system/bin:/system/xbin:/vendor/bin"
            pb.environment()["TERM"] = "xterm"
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
        output.append(s)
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
        append("$username@xeno:~$ $cmd\n")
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

    override fun onDestroy() { try { shell?.destroy() } catch (_: Exception) {}; super.onDestroy() }
}
