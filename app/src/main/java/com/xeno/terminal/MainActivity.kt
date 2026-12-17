package com.xeno.terminal

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Build
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * XENO Terminal v5.0 — realistic professional terminal.
 * Pure black fullscreen monospace terminal. No dashboard, no cards, no emoji.
 * Real shells preserved: Android /system/bin/sh, Alpine Linux via PRoot,
 * root su shell, root Linux. Nothing is faked: permission errors are shown as-is.
 */
class MainActivity : Activity() {
    private val black = Color.BLACK
    private val dim = Color.parseColor("#8A8A8A")
    private val errRed = Color.parseColor("#FF5555")
    private val keyBg = Color.parseColor("#161616")
    private val keyFg = Color.parseColor("#CCCCCC")

    // Themes: name -> (main text, prompt/accent)
    private val themes = linkedMapOf(
        "green" to (Color.parseColor("#33FF66") to Color.parseColor("#00E5FF")),
        "white" to (Color.parseColor("#EDEDED") to Color.parseColor("#33FF66")),
        "cyan" to (Color.parseColor("#4DD0E1") to Color.parseColor("#FFFFFF")),
        "amber" to (Color.parseColor("#FFB000") to Color.parseColor("#FFE082"))
    )
    private var themeName = "green"
    private val fg get() = themes[themeName]!!.first
    private val accent get() = themes[themeName]!!.second
    private var fontSize = 14f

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
    private lateinit var titleBar: TextView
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
    private var pendingCommand: String? = null
    private var terminalShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("xeno_terminal", Context.MODE_PRIVATE)
        themeName = prefs.getString("theme", "green") ?: "green"
        if (themeName !in themes) themeName = "green"
        fontSize = prefs.getFloat("font_size", 14f)
        home = File(filesDir, "home").apply { mkdirs() }
        cwd = home
        setupHome()
        pendingCommand = intent?.getStringExtra("command") ?: intent?.getStringExtra("xeno_command")
        if (prefs.contains("user")) showLogin() else showCreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val cmd = intent.getStringExtra("command") ?: intent.getStringExtra("xeno_command")
        if (!cmd.isNullOrBlank()) {
            if (terminalShown) runExternalCommand(cmd) else pendingCommand = cmd
        }
    }

    private fun runExternalCommand(cmd: String) {
        // Multi-line script from XENO Guide Book: run as one shell script
        append(promptText() + "[guide config]\n")
        sendShell(cmd)
    }

    private fun setupHome() {
        listOf("Documents", "Downloads", "Projects", "scripts").forEach { File(home, it).mkdirs() }
        val readme = File(home, "README.txt")
        if (!readme.exists()) readme.writeText(
            "XENO Terminal\n\nType 'help' for commands.\n" +
            "Type 'linux' for Alpine Linux (PRoot), 'root' for a root shell if this device is rooted.\n")
        val hello = File(home, "scripts/hello.sh")
        if (!hello.exists()) { hello.writeText("#!/system/bin/sh\necho \"Hello from XENO Terminal\"\ndate\n"); hello.setExecutable(true) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------- minimal login ----------
    private fun authScreen(create: Boolean) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(black)
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        root.addView(TextView(this).apply {
            text = "xeno@android:~\$ login"
            setTextColor(fg); textSize = 15f; typeface = Typeface.MONOSPACE
        })
        root.addView(TextView(this).apply {
            text = if (create) "Create your local account (stored only on this device)." else "Enter your local account."
            setTextColor(dim); textSize = 13f; typeface = Typeface.MONOSPACE
            setPadding(0, dp(6), 0, dp(20))
        })
        fun field(hint: String, pass: Boolean): EditText = EditText(this).apply {
            this.hint = hint; setHintTextColor(dim); setTextColor(fg); textSize = 15f
            typeface = Typeface.MONOSPACE; setBackgroundColor(Color.parseColor("#0D0D0D"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            if (pass) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        val userField = field("username", false)
        val passField = field("password", true)
        val msg = TextView(this).apply { setTextColor(errRed); typeface = Typeface.MONOSPACE; textSize = 13f }
        root.addView(userField); root.addView(passField); root.addView(msg)
        root.addView(Button(this).apply {
            text = if (create) "[ create account ]" else "[ login ]"
            setTextColor(black); textSize = 15f; typeface = Typeface.MONOSPACE; isAllCaps = false
            setBackgroundColor(fg)
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(14) }
            setOnClickListener {
                val u = userField.text.toString().trim(); val p = passField.text.toString()
                if (u.isEmpty() || p.length < 4) { msg.text = "username required, password at least 4 characters"; return@setOnClickListener }
                if (create) {
                    val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
                    prefs.edit().putString("user", u).putString("salt", salt).putString("hash", hash(salt, p)).apply()
                    username = u; showTerminal()
                } else {
                    val ok = u == prefs.getString("user", "") && hash(prefs.getString("salt", "")!!, p) == prefs.getString("hash", "")
                    if (ok) { username = u; showTerminal() } else msg.text = "login incorrect"
                }
            }
        })
        setContentView(root)
    }
    private fun showCreate() = authScreen(true)
    private fun showLogin() = authScreen(false)
    private fun hash(salt: String, p: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$p".toByteArray()).joinToString("") { "%02x".format(it) }

    // ---------- fullscreen terminal ----------
    private fun showTerminal() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(black) }

        // Minimal toolbar: session label + menu / font controls (text only)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0A0A0A"))
            setPadding(dp(10), dp(4), dp(6), dp(4))
        }
        titleBar = TextView(this).apply {
            setTextColor(dim); textSize = 12f; typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        fun barBtn(t: String, a: () -> Unit) = Button(this).apply {
            text = t; setTextColor(keyFg); textSize = 13f; typeface = Typeface.MONOSPACE; isAllCaps = false
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(-2, dp(36))
            setOnClickListener { a() }
        }
        bar.addView(titleBar)
        bar.addView(barBtn("A-") { setFont(fontSize - 1f) })
        bar.addView(barBtn("A+") { setFont(fontSize + 1f) })
        bar.addView(barBtn("[menu]") { mainMenu() })
        root.addView(bar)

        output = TextView(this).apply {
            setTextColor(fg); textSize = fontSize; typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(6), dp(8), dp(6)); setTextIsSelectable(true)
            setLineSpacing(0f, 1.15f)
        }
        scroll = ScrollView(this).apply {
            setBackgroundColor(black)
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            addView(output)
            setOnClickListener { focusInput() }
        }
        root.addView(scroll)

        // Extra keys, two plain rows
        fun keyBtn(label: String, action: () -> Unit): Button = Button(this).apply {
            text = label; setTextColor(keyFg); textSize = 12f; isAllCaps = false
            typeface = Typeface.MONOSPACE; setBackgroundColor(keyBg)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) }
            setOnClickListener { action() }
        }
        fun keyRow(vararg keys: Pair<String, () -> Unit>): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            keys.forEach { (label, act) -> addView(keyBtn(label, act)) }
        }
        fun insertText(t: String) {
            val pos = input.selectionStart.coerceAtLeast(0)
            suppressWatcher = true
            input.text.insert(pos, t); input.setSelection(pos + t.length)
            suppressWatcher = false; focusInput()
        }
        fun moveCursor(delta: Int) {
            input.setSelection((input.selectionStart + delta).coerceIn(0, input.text.length)); focusInput()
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
            suppressWatcher = false; focusInput()
        }
        root.addView(keyRow(
            "ESC" to { suppressWatcher = true; input.setText(""); suppressWatcher = false; append("^C\n"); interruptShell() },
            "/" to { insertText("/") },
            "-" to { insertText("-") },
            "HOME" to { input.setSelection(0); focusInput() },
            "UP" to { histMove(-1) },
            "END" to { input.setSelection(input.text.length); focusInput() },
            "PGUP" to { scroll.post { scroll.smoothScrollBy(0, -scroll.height) } }
        ))
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(keyBtn("TAB") { completeTab() })
        ctrlBtn = keyBtn("CTRL") { setCtrl(!ctrlActive) }
        altBtn = keyBtn("ALT") { setAlt(!altActive) }
        row2.addView(ctrlBtn); row2.addView(altBtn)
        row2.addView(keyBtn("LEFT") { moveCursor(-1) })
        row2.addView(keyBtn("DOWN") { histMove(1) })
        row2.addView(keyBtn("RIGHT") { moveCursor(1) })
        row2.addView(keyBtn("PGDN") { scroll.post { scroll.smoothScrollBy(0, scroll.height) } })
        root.addView(row2)

        // Prompt + direct input line
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(black); setPadding(dp(8), dp(2), dp(8), dp(8))
        }
        prompt = TextView(this).apply {
            setTextColor(accent); textSize = fontSize; typeface = Typeface.MONOSPACE
        }
        input = EditText(this).apply {
            setTextColor(fg); textSize = fontSize; typeface = Typeface.MONOSPACE
            setBackgroundColor(Color.TRANSPARENT); setPadding(dp(4), dp(6), dp(4), dp(6))
            imeOptions = EditorInfo.IME_ACTION_DONE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            isSingleLine = false; maxLines = 4
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_DONE ||
                    (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                    submit(); true
                } else false
            }
            setOnKeyListener { _, code, ev ->
                if (ev.action == KeyEvent.ACTION_DOWN) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_UP -> { histMove(-1); return@setOnKeyListener true }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { histMove(1); return@setOnKeyListener true }
                        KeyEvent.KEYCODE_TAB -> { completeTab(); return@setOnKeyListener true }
                    }
                }
                false
            }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                if (suppressWatcher || c == 0 || s == null) return
                // Enter inside multiline input submits (unless line ends with backslash)
                if (s[a + c - 1] == '\n') {
                    val text = input.text.toString()
                    if (!text.trimEnd('\n').endsWith("\\")) {
                        suppressWatcher = true
                        input.setText(text.replace("\n", ""))
                        suppressWatcher = false
                        submit()
                    }
                    return
                }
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
        root.addView(inputRow)

        setContentView(root)
        updatePrompt()
        startShell()
        terminalShown = true
        append("XENO Terminal 5.1 -- Android ${Build.VERSION.RELEASE} (${Build.MODEL})\n")
        append("Type 'help' for commands. 'linux' = Alpine Linux, 'root' = root shell (rooted devices only).\n\n")
        focusInput()
        pendingCommand?.let { cmd ->
            pendingCommand = null
            if (cmd.isNotBlank()) android.os.Handler(mainLooper).postDelayed({ runExternalCommand(cmd) }, 700)
        }
    }

    private fun focusInput() {
        if (!::input.isInitialized) return
        input.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun setFont(size: Float) {
        fontSize = size.coerceIn(10f, 22f)
        prefs.edit().putFloat("font_size", fontSize).apply()
        if (::output.isInitialized) output.textSize = fontSize
        if (::input.isInitialized) input.textSize = fontSize
        if (::prompt.isInitialized) prompt.textSize = fontSize
    }

    private fun setTheme(name: String) {
        themeName = name
        prefs.edit().putString("theme", name).apply()
        // Rebuild terminal view with new colours; shell process keeps running.
        val saved = if (::output.isInitialized) output.text else ""
        showTerminalKeepShell()
        if (saved.isNotEmpty()) { output.text = ""; append(saved.toString()) }
    }

    private fun showTerminalKeepShell() {
        val proc = shell; val pin = shellIn
        val wasLinux = linuxMode; val wasRoot = rootMode
        showTerminal()
        // showTerminal started a fresh shell; restore previous session instead
        try { shell?.destroy() } catch (_: Exception) {}
        shell = proc; shellIn = pin; linuxMode = wasLinux; rootMode = wasRoot
        updatePrompt()
    }

    private fun mainMenu() {
        val items = arrayOf(
            "Session: Android shell",
            "Session: Alpine Linux (PRoot)",
            "Session: Root shell (su)",
            "Session: Root Linux",
            "Install tools (Linux)",
            "Download manager (Linux)",
            "Update Linux packages",
            "Backup / restore / repair Linux",
            "Diagnostics",
            "Clear screen",
            "Theme: green", "Theme: white", "Theme: cyan", "Theme: amber",
            "Help"
        )
        AlertDialog.Builder(this).setTitle("xeno terminal")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> { linuxMode = false; rootMode = false; try { shell?.destroy() } catch (_: Exception) {}; updatePrompt(); startShell() }
                    1 -> linuxButton()
                    2 -> rootButton()
                    3 -> rootLinuxButton()
                    4 -> installerDialog()
                    5 -> downloadDialog()
                    6 -> linuxCmd("apk update && apk upgrade")
                    7 -> backupRestoreDialog()
                    8 -> diagnostics()
                    9 -> output.text = ""
                    10 -> setTheme("green")
                    11 -> setTheme("white")
                    12 -> setTheme("cyan")
                    13 -> setTheme("amber")
                    14 -> printHelp()
                }
                focusInput()
            }.show()
    }

    private fun setCtrl(on: Boolean) {
        ctrlActive = on
        ctrlBtn?.setTextColor(if (on) fg else keyFg)
        ctrlBtn?.setBackgroundColor(if (on) Color.parseColor("#1E3A24") else keyBg)
    }
    private fun setAlt(on: Boolean) {
        altActive = on
        altBtn?.setTextColor(if (on) fg else keyFg)
        altBtn?.setBackgroundColor(if (on) Color.parseColor("#1E3A24") else keyBg)
    }
    private fun handleCtrl(ch: Char) {
        when (ch) {
            'c' -> { append("^C\n"); interruptShell() }
            'a' -> input.setSelection(0)
            'e' -> input.setSelection(input.text.length)
            'l' -> output.text = ""
            'u' -> { suppressWatcher = true; input.setText(""); suppressWatcher = false }
            'd' -> { append("^D\n"); interruptShell() }
            else -> append("^${ch.uppercaseChar()}\n")
        }
        focusInput()
    }
    private fun interruptShell() {
        try {
            val pidField = shell?.javaClass?.getDeclaredField("pid")?.apply { isAccessible = true }
            val pid = pidField?.getInt(shell) ?: -1
            if (pid > 0) {
                Runtime.getRuntime().exec(arrayOf("/system/bin/sh", "-c", "kill -INT -$pid 2>/dev/null; pkill -INT -P $pid 2>/dev/null"))
            }
        } catch (_: Exception) {}
        try { shell?.destroy() } catch (_: Exception) {}
        startShell()
        if (!linuxMode && !rootMode) sendShell("cd '${cwd!!.absolutePath}'")
    }
    private fun completeTab() {
        val text = input.text.toString()
        val parts = text.split(" ")
        val last = parts.lastOrNull() ?: return
        if (last.isEmpty()) return
        val dir = cwd ?: home
        val matches = dir.listFiles()?.filter { it.name.startsWith(last) }?.map { if (it.isDirectory) it.name + "/" else it.name } ?: emptyList()
        val cmds = listOf("ls","cd","pwd","cat","echo","mkdir","touch","rm","cp","mv","date","whoami","clear","help","ping","df","du","sh","linux","root","exit")
            .filter { it.startsWith(last) }
        val all = if (parts.size == 1) (cmds + matches).distinct() else matches
        when {
            all.size == 1 -> {
                val completed = (parts.dropLast(1) + all[0]).joinToString(" ")
                suppressWatcher = true; input.setText(completed); input.setSelection(completed.length); suppressWatcher = false
            }
            all.isNotEmpty() -> append(all.joinToString("  ") + "\n")
            else -> append("no completion for: $last\n")
        }
        focusInput()
    }

    private fun promptText() = when {
        linuxMode && rootMode -> "root@xeno-linux:~# "
        linuxMode -> "root@alpine:~# "
        rootMode -> "root@android:~# "
        else -> "$username@android:~\$ "
    }
    private fun sessionLabel() = when {
        linuxMode && rootMode -> "root linux (su + proot)"
        linuxMode -> "alpine linux (proot)"
        rootMode -> "root shell (su)"
        else -> "android shell"
    }
    private fun updatePrompt() {
        if (::prompt.isInitialized) prompt.text = promptText()
        if (::titleBar.isInitialized) titleBar.text = "xeno terminal -- ${sessionLabel()}"
    }

    private fun printHelp() {
        append("""
commands:
  ls cd pwd cat echo mkdir touch rm cp mv date whoami clear exit
  linux        Alpine Linux session (installs on first use, ~4 MB download)
  root         root shell via su (only if this device is rooted)
  rootlinux    Alpine Linux with real root (su + PRoot)
  install      tool installer (bash/python/node/git/... inside Linux)
  update       apk update && apk upgrade (Linux)
  diag         diagnostics
  help         this text
keys: TAB complete, CTRL+C interrupt, CTRL+L clear, UP/DOWN history
note: Android shell is toybox. Linux tools exist only after you install
them inside the Alpine session (apk add ...). Nothing is preinstalled
beyond what the first Linux setup adds (bash, curl, wget, git).
""".trimIndent() + "\n")
    }

    private fun startShell() {
        try {
            val pb: ProcessBuilder
            if (linuxMode && rootMode) {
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
            val proc = pb.start()
            shell = proc
            shellIn = BufferedWriter(OutputStreamWriter(proc.outputStream))
            thread {
                try {
                    val reader = BufferedReader(InputStreamReader(proc.inputStream))
                    val buf = CharArray(2048)
                    while (true) {
                        val n = reader.read(buf); if (n <= 0) break
                        val s = String(buf, 0, n)
                        runOnUiThread { append(s) }
                    }
                } catch (_: Exception) {}
            }
        } catch (e: Exception) { append("shell failed to start: ${e.message}\n") }
    }

    private fun append(s: String) {
        if (!::output.isInitialized) return
        val lower = s.lowercase()
        val color = when {
            lower.contains("error") || lower.contains("permission denied") ||
            lower.contains("not found") || lower.contains("failed") ||
            lower.contains("no such") -> errRed
            else -> fg
        }
        val span = SpannableString(s)
        span.setSpan(ForegroundColorSpan(color), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        output.append(span)
        // keep buffer bounded
        if (output.text.length > 200_000) {
            val t = output.text
            output.text = t.subSequence(t.length - 100_000, t.length)
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun submit() {
        val cmd = input.text.toString().trim()
        suppressWatcher = true; input.setText(""); suppressWatcher = false
        if (cmd.isEmpty()) { append(promptText() + "\n"); return }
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
        if (cmd == "rootlinux") { rootLinuxButton(); return }
        if (cmd == "install") { installerDialog(); return }
        if (cmd == "update") { linuxCmd("apk update && apk upgrade"); return }
        if (cmd == "diag") { diagnostics(); return }
        if (rootMode) {
            if (cmd == "exit") { exitRoot(); return }
            if (cmd == "clear") { output.text = ""; return }
            sendShell(cmd); return
        }
        when {
            cmd == "clear" -> { output.text = ""; return }
            cmd == "help" -> { printHelp(); return }
            cmd == "pwd" -> { append("${cwd!!.absolutePath}\n"); return }
            cmd == "whoami" -> { append("$username\n"); return }
            cmd == "exit" -> { append("logout\n"); return }
            cmd.startsWith("cd ") || cmd == "cd" -> {
                val target = cmd.removePrefix("cd").trim().ifEmpty { "~" }
                val dest = when {
                    target == "~" -> home
                    target.startsWith("/") -> File(target)
                    target.startsWith("~/") -> File(home, target.drop(2))
                    else -> File(cwd, target)
                }.canonicalFile
                if (dest.isDirectory) { cwd = dest; sendShell("cd '${dest.absolutePath}'") }
                else append("cd: no such directory: $target\n")
                return
            }
        }
        sendShell(cmd)
    }

    private fun sendShell(cmd: String) {
        try { shellIn?.apply { write(cmd + "\n"); flush() } }
        catch (e: Exception) { append("error: ${e.message}\n"); startShell() }
    }

    private fun linuxButton() {
        if (linuxMode) { append("already in Alpine Linux session. Type 'exit' to leave.\n"); return }
        if (!LinuxManager.isArm64()) { append("error: Linux session requires an arm64 device.\n"); return }
        if (!LinuxManager.hasProot(this)) {
            append("error: PRoot binary missing in this build. Linux session unavailable.\n"); return
        }
        if (!LinuxManager.isInstalled(this)) {
            if (linuxInstalling) { append("install already in progress...\n"); return }
            linuxInstalling = true
            append("installing Alpine Linux (downloading rootfs)...\n")
            thread {
                try { LinuxManager.install(this) { msg -> runOnUiThread { append(stripEmoji(msg)) } } }
                catch (e: Exception) { runOnUiThread { append("error: install failed: ${e.message}\n") } }
                linuxInstalling = false
            }
            return
        }
        enterLinux()
    }

    /** Backend messages may contain symbols; UI must stay plain text. */
    private fun stripEmoji(s: String): String =
        s.replace(Regex("[\\u2600-\\u27BF\\uD83C-\\uDBFF\\uDC00-\\uDFFF\\uFE0F]"), "").replace(Regex(" {2,}"), " ")

    private fun enterLinux() {
        LinuxManager.ensureProfile(this)
        linuxMode = true
        try { shell?.destroy() } catch (_: Exception) {}
        append("starting Alpine Linux (PRoot)...\n")
        updatePrompt(); startShell()
        if (!prefs.getBoolean("linux_setup_done", false)) {
            prefs.edit().putBoolean("linux_setup_done", true).apply()
            append("first setup: installing bash, curl, wget, git (needs internet)...\n")
            android.os.Handler(mainLooper).postDelayed({
                sendShell("apk add --no-cache bash curl wget git ca-certificates && echo 'setup done. Type bash for Bash shell.'")
            }, 1500)
        }
    }

    private fun logError(msg: String) {
        try { File(filesDir, "error.log").appendText("${java.util.Date()} $msg\n") } catch (_: Exception) {}
    }

    private fun rootButton() {
        append(stripEmoji(RootManager.detect(this).summary()))
        if (rootMode && !linuxMode) { append("already in root shell. Type 'exit' to leave.\n"); return }
        append("requesting su authorization...\n")
        thread {
            when (val r = RootManager.requestRoot()) {
                is RootManager.RootResult.Granted -> runOnUiThread {
                    rootGranted = true; rootMode = true; linuxMode = false
                    append("root granted: ${r.idOutput}\n")
                    try { shell?.destroy() } catch (_: Exception) {}
                    updatePrompt(); startShell()
                    sendShell("id; uname -a")
                }
                is RootManager.RootResult.Denied -> runOnUiThread {
                    logError("root denied: ${r.detail}")
                    append("error: root denied: ${r.detail}\nCheck that this app is allowed in Magisk/KernelSU/APatch. No fake root is provided.\n")
                }
                RootManager.RootResult.NoSu -> runOnUiThread {
                    append("error: no su binary found. This device is not rooted, or the root manager is hidden.\n")
                }
            }
        }
    }

    private fun exitRoot() {
        rootMode = false
        try { shellIn?.apply { write("exit\n"); flush() } } catch (_: Exception) {}
        try { shell?.destroy() } catch (_: Exception) {}
        append("left root shell.\n")
        updatePrompt(); startShell()
    }

    private fun rootLinuxButton() {
        if (!LinuxManager.isInstalled(this)) { append("install Alpine Linux first (type 'linux').\n"); linuxButton(); return }
        append("root linux: PRoot will run under su (real privileged session).\n")
        thread {
            when (val r = RootManager.requestRoot()) {
                is RootManager.RootResult.Granted -> runOnUiThread {
                    rootGranted = true; rootMode = true
                    append("root granted: ${r.idOutput}\n")
                    enterLinux()
                }
                is RootManager.RootResult.Denied -> runOnUiThread { append("error: root denied: ${r.detail}\n") }
                RootManager.RootResult.NoSu -> runOnUiThread { append("error: no su binary. Use the normal Linux session instead.\n") }
            }
        }
    }

    private fun linuxCmd(cmd: String) {
        if (!LinuxManager.isInstalled(this)) {
            append("Alpine Linux is not installed yet.\n"); linuxButton(); return
        }
        if (!linuxMode) enterLinux()
        append(promptText() + cmd + "\n")
        android.os.Handler(mainLooper).postDelayed({ sendShell(cmd) }, if (prefs.getBoolean("linux_setup_done", false)) 800 else 2500)
    }

    private fun inputDialog(title: String, hint: String, ok: String, action: (String) -> Unit) {
        val field = EditText(this).apply {
            this.hint = hint; setTextColor(Color.WHITE); setHintTextColor(dim); typeface = Typeface.MONOSPACE
        }
        AlertDialog.Builder(this)
            .setTitle(title).setView(field)
            .setPositiveButton(ok) { _, _ -> val v = field.text.toString().trim(); if (v.isNotEmpty()) action(v) }
            .setNegativeButton("cancel", null).show()
    }

    private fun installerDialog() {
        val items = arrayOf(
            "bash", "python3 + pip", "node.js + npm", "git",
            "build tools (gcc/make)", "curl + wget", "openssh client", "tmux + htop",
            "apk package (type name)", "pip install...", "npm install -g...",
            "git clone...", "custom script (URL)...", "about apt / dpkg"
        )
        AlertDialog.Builder(this).setTitle("install tools (inside Alpine Linux)")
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
                    8 -> inputDialog("apk package", "e.g. ffmpeg neofetch", "install") { v ->
                        if (v.matches(Regex("[A-Za-z0-9@._+\\- ]+"))) linuxCmd("apk add --no-cache $v")
                        else append("error: invalid package name.\n")
                    }
                    9 -> inputDialog("pip install", "e.g. requests", "install") { v ->
                        linuxCmd("apk add --no-cache python3 py3-pip >/dev/null 2>&1; pip3 install --break-system-packages $v")
                    }
                    10 -> inputDialog("npm install -g", "e.g. yarn", "install") { v ->
                        linuxCmd("apk add --no-cache nodejs npm >/dev/null 2>&1; npm install -g $v")
                    }
                    11 -> inputDialog("git clone", "https://github.com/user/repo.git", "clone") { v ->
                        linuxCmd("apk add --no-cache git >/dev/null 2>&1; cd /root && git clone $v")
                    }
                    12 -> inputDialog("custom script URL", "https://example.com/install.sh", "next") { v ->
                        AlertDialog.Builder(this).setTitle("warning")
                            .setMessage("This script will run with full access inside your Linux environment. Do not run scripts you do not trust.\n\n$v")
                            .setPositiveButton("run it") { _, _ ->
                                linuxCmd("apk add --no-cache curl >/dev/null 2>&1; curl -fsSL '$v' -o /tmp/xeno-install.sh && sh /tmp/xeno-install.sh")
                            }
                            .setNegativeButton("cancel", null).show()
                    }
                    13 -> append("Alpine Linux uses apk as its package manager (apt/dpkg are Debian).\n" +
                        "An apt shim is provided: apt install X = apk add X; update/upgrade/remove/search also work.\n" +
                        "Debian .deb packages do not run directly on Alpine (musl vs glibc).\n")
                }
                focusInput()
            }.show()
    }

    private fun downloadDialog() {
        val items = arrayOf("download from URL", "list downloads")
        AlertDialog.Builder(this).setTitle("download manager (Linux)")
            .setItems(items) { _, i ->
                if (i == 0) inputDialog("download URL", "https://example.com/file.zip", "download") { v ->
                    linuxCmd("mkdir -p /root/Downloads && cd /root/Downloads && (wget '$v' || curl -LO '$v') && ls -lh")
                } else linuxCmd("ls -lh /root/Downloads 2>/dev/null; ls -lh ~/xeno-home/Downloads 2>/dev/null")
            }.show()
    }

    private fun backupRestoreDialog() {
        val items = arrayOf("backup Linux environment", "restore newest backup", "repair (reinstall Linux)")
        AlertDialog.Builder(this).setTitle("linux environment")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> { append("backing up...\n"); thread {
                        try { LinuxManager.backup(this) { m -> runOnUiThread { append(stripEmoji(m)) } } }
                        catch (e: Exception) { logError("backup: ${e.message}"); runOnUiThread { append("error: backup failed: ${e.message}\n") } }
                    } }
                    1 -> AlertDialog.Builder(this).setTitle("restore?")
                        .setMessage("Current Linux environment will be replaced by the newest backup. Continue?")
                        .setPositiveButton("restore") { _, _ ->
                            if (linuxMode) exitLinux()
                            thread { try { LinuxManager.restore(this) { m -> runOnUiThread { append(stripEmoji(m)) } } }
                                catch (e: Exception) { runOnUiThread { append("error: restore failed: ${e.message}\n") } } }
                        }.setNegativeButton("cancel", null).show()
                    2 -> AlertDialog.Builder(this).setTitle("repair?")
                        .setMessage("Linux rootfs will be deleted and Alpine reinstalled. Installed tools will be lost (backup first).")
                        .setPositiveButton("repair") { _, _ ->
                            if (linuxMode) exitLinux()
                            prefs.edit().putBoolean("linux_setup_done", false).apply()
                            thread { try { LinuxManager.install(this) { m -> runOnUiThread { append(stripEmoji(m)) } } }
                                catch (e: Exception) { runOnUiThread { append("error: repair failed: ${e.message}\n") } } }
                        }.setNegativeButton("cancel", null).show()
                }
            }.show()
    }

    private fun diagnostics() {
        append(stripEmoji(RootManager.detect(this).summary()))
        append("linux installed: ${LinuxManager.isInstalled(this)} | proot: ${LinuxManager.hasProot(this)} | arm64: ${LinuxManager.isArm64()}\n")
        append("session: ${sessionLabel()} | root granted this session: $rootGranted\n")
        val log = File(filesDir, "error.log")
        append("-- error log (last 15 lines) --\n")
        append(if (log.exists()) log.readLines().takeLast(15).joinToString("\n") + "\n" else "(empty)\n")
        runCmd("df -h /data | tail -1; free -m 2>/dev/null | head -2; uptime")
    }

    private fun exitLinux() {
        linuxMode = false; rootMode = false
        try { shellIn?.apply { write("exit\n"); flush() } } catch (_: Exception) {}
        try { shell?.destroy() } catch (_: Exception) {}
        append("back to android shell.\n")
        updatePrompt(); startShell()
    }

    override fun onDestroy() { try { shell?.destroy() } catch (_: Exception) {}; super.onDestroy() }
}
