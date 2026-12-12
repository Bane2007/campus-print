package app.linkeen.campusprint

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlin.concurrent.thread

/**
 * "My jobs": lists the user's Waiting / Printed jobs from the SafeQ portal and
 * lets them delete one. Needs a login (password), used only for this session and
 * never stored. Printing itself still needs no password - this screen is separate.
 */
class JobsActivity : AppCompatActivity() {

    private var safeq: Safeq? = null
    private var folder = "WAITING"
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var waitingBtn: Button
    private lateinit var printedBtn: Button
    private val pad by lazy { (16 * resources.displayMetrics.density).toInt() }

    private fun user() = getSharedPreferences("campusprint", MODE_PRIVATE).getString("user", "") ?: ""

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        root.addView(col)

        col.addView(TextView(this).apply { text = "My jobs"; textSize = 22f; setPadding(0, 0, 0, pad) })

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        waitingBtn = Button(this).apply { text = "Waiting"; setOnClickListener { switchFolder("WAITING") } }
        printedBtn = Button(this).apply { text = "Printed"; setOnClickListener { switchFolder("PRINTED") } }
        val refresh = Button(this).apply { text = "↻"; setOnClickListener { load() } }
        tabs.addView(waitingBtn); tabs.addView(printedBtn); tabs.addView(refresh)
        col.addView(tabs)

        status = TextView(this).apply { setPadding(0, pad, 0, pad) }
        col.addView(status)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)

        setContentView(root)
        if (user().isEmpty()) { status.text = "Set your entry number on the main screen first."; return }
        ensureLogin { load() }
    }

    private fun switchFolder(f: String) { folder = f; load() }

    private fun ensureLogin(then: () -> Unit) {
        if (safeq != null) { then(); return }
        val input = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        AlertDialog.Builder(this)
            .setTitle("Log in as ${user()}")
            .setMessage("Your password is used only to load your jobs. It is not saved.")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Log in") { _, _ ->
                val pw = input.text.toString()
                status.text = "Logging in..."
                thread {
                    try {
                        val s = Safeq(user()); s.login(pw); safeq = s
                        runOnUiThread { status.text = ""; then() }
                    } catch (e: Exception) {
                        runOnUiThread { status.text = e.message ?: "Login failed." }
                    }
                }
            }
            .setNegativeButton("Back") { _, _ -> finish() }
            .show()
    }

    private fun load() {
        val s = safeq ?: run { ensureLogin { load() }; return }
        waitingBtn.alpha = if (folder == "WAITING") 1f else 0.5f
        printedBtn.alpha = if (folder == "PRINTED") 1f else 0.5f
        status.text = "Loading..."
        thread {
            try {
                val jobs = s.jobs(folder)
                runOnUiThread { render(jobs) }
            } catch (e: Safeq.AuthException) {
                safeq = null
                runOnUiThread { status.text = e.message ?: ""; ensureLogin { load() } }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Could not load: ${e.message}" }
            }
        }
    }

    private fun render(jobs: List<Safeq.Job>) {
        list.removeAllViews()
        status.text = if (jobs.isEmpty()) "No ${folder.lowercase()} jobs." else ""
        for (j in jobs) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, pad / 2, 0, pad / 2)
            }
            val txt = TextView(this).apply {
                text = "${j.title}\n${j.when_}"
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val del = Button(this).apply { text = "Delete"; setOnClickListener { confirmDelete(j) } }
            row.addView(txt); row.addView(del)
            list.addView(row)
            list.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                setBackgroundColor(0x33888888)
            })
        }
    }

    private fun confirmDelete(j: Safeq.Job) {
        AlertDialog.Builder(this)
            .setTitle("Delete job?")
            .setMessage(j.title)
            .setPositiveButton("Delete") { _, _ ->
                val s = safeq ?: return@setPositiveButton
                status.text = "Deleting..."
                thread {
                    try { s.delete(j.id); runOnUiThread { load() } }
                    catch (e: Exception) { runOnUiThread { status.text = e.message ?: "Delete failed." } }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
