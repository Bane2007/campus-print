package app.linkeen.campusprint

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import kotlin.concurrent.thread

/**
 * One screen: pick / receive a PDF, set your entry number once, choose options, print.
 * No password. Job lands in your SafeQ pull queue; release at any printer with card or PIN.
 * Must be on campus wifi.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var userField: EditText
    private lateinit var status: TextView
    private lateinit var printBtn: Button
    private lateinit var fileLabel: TextView
    private lateinit var copies: EditText
    private lateinit var sides: Spinner
    private lateinit var colour: Spinner
    private lateinit var paper: Spinner
    private lateinit var dpi: Spinner

    private lateinit var preview: ImageView
    private lateinit var navRow: LinearLayout
    private lateinit var pageInfo: TextView
    private lateinit var prevBtn: Button
    private lateinit var nextBtn: Button

    private var pdfUri: Uri? = null
    private val PICK = 1

    private var renderer: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null
    private var pageIndex = 0

    private fun prefs() = getSharedPreferences("campusprint", MODE_PRIVATE)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(col)

        col.addView(TextView(this).apply {
            text = "Campus Print"; textSize = 24f; setPadding(0, 0, 0, pad / 2)
        })
        col.addView(TextView(this).apply {
            text = "Share a PDF here, or pick one below. On campus wifi only."
            setPadding(0, 0, 0, pad)
        })

        col.addView(label("Entry number"))
        userField = EditText(this).apply {
            hint = "e.g. 24a1eenb0077"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs().getString("user", ""))
        }
        col.addView(userField)

        fileLabel = TextView(this).apply { setPadding(0, pad, 0, 0); text = "No file chosen." }
        col.addView(fileLabel)

        val pick = Button(this).apply { text = "Choose a PDF"; setOnClickListener { pickFile() } }
        col.addView(pick)

        // --- PDF preview ---
        preview = ImageView(this).apply {
            adjustViewBounds = true
            setBackgroundColor(Color.parseColor("#20000000"))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = pad }
        }
        col.addView(preview)
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; visibility = View.GONE }
        prevBtn = Button(this).apply { text = "‹ Prev"; setOnClickListener { showPage(pageIndex - 1) } }
        nextBtn = Button(this).apply { text = "Next ›"; setOnClickListener { showPage(pageIndex + 1) } }
        pageInfo = TextView(this).apply { setPadding(pad, 0, pad, 0); gravity = Gravity.CENTER }
        nav.addView(prevBtn); nav.addView(pageInfo); nav.addView(nextBtn)
        col.addView(nav)
        navRow = nav

        // options
        col.addView(label("Copies"))
        copies = EditText(this).apply { setText("1"); inputType = InputType.TYPE_CLASS_NUMBER }
        col.addView(copies)
        sides = spinner(col, "Sides", listOf("Ask at printer", "1-sided", "2-sided"))
        colour = spinner(col, "Colour", listOf("Ask at printer", "Black & white", "Colour"))
        paper = spinner(col, "Paper size", listOf("Default", "A4", "A3", "A5", "LETTER", "LEGAL"))
        dpi = spinner(col, "Quality (DPI)", listOf("Default", "300", "600", "1200"))

        printBtn = Button(this).apply {
            text = "PRINT"; textSize = 16f; setPadding(0, pad, 0, pad)
            setOnClickListener { doPrint() }
        }
        col.addView(printBtn)

        status = TextView(this).apply { setPadding(0, pad, 0, 0); gravity = Gravity.START }
        col.addView(status)

        col.addView(Button(this).apply {
            text = "My jobs (view / delete)"
            setOnClickListener { startActivity(Intent(this@MainActivity, JobsActivity::class.java)) }
        })

        setContentView(root)
        handleIntent(intent)
    }

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); if (i != null) handleIntent(i) }

    private fun handleIntent(i: Intent) {
        val uri: Uri? = when (i.action) {
            Intent.ACTION_SEND -> i.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> i.data
            else -> null
        }
        if (uri != null) setFile(uri)
    }

    private fun setFile(uri: Uri) {
        pdfUri = uri
        fileLabel.text = "File: " + (nameOf(uri) ?: "selected PDF")
        openPreview(uri)
    }

    private fun openPreview(uri: Uri) {
        closeRenderer()
        try {
            val cache = File(cacheDir, "preview.pdf")
            contentResolver.openInputStream(uri)!!.use { inp ->
                cache.outputStream().use { inp.copyTo(it) }
            }
            pfd = ParcelFileDescriptor.open(cache, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd!!)
            pageIndex = 0
            showPage(0)
            preview.visibility = View.VISIBLE
            navRow.visibility = if ((renderer?.pageCount ?: 1) > 1) View.VISIBLE else View.GONE
        } catch (e: Exception) {
            closeRenderer()
            preview.visibility = View.GONE
            navRow.visibility = View.GONE
            fileLabel.text = "${fileLabel.text}  (preview unavailable)"
        }
    }

    private fun showPage(idx: Int) {
        val r = renderer ?: return
        if (idx < 0 || idx >= r.pageCount) return
        pageIndex = idx
        val page = r.openPage(idx)
        val targetW = resources.displayMetrics.widthPixels
        val scale = targetW.toFloat() / page.width
        val h = (page.height * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(targetW, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        page.close()
        preview.setImageBitmap(bmp)
        pageInfo.text = "Page ${idx + 1} / ${r.pageCount}"
        prevBtn.isEnabled = idx > 0
        nextBtn.isEnabled = idx < r.pageCount - 1
    }

    private fun closeRenderer() {
        try { renderer?.close() } catch (e: Exception) {}
        try { pfd?.close() } catch (e: Exception) {}
        renderer = null; pfd = null
    }

    override fun onDestroy() { super.onDestroy(); closeRenderer() }

    private fun nameOf(uri: Uri): String? {
        return try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
        } catch (e: Exception) { null }
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/pdf"
        }
        startActivityForResult(i, PICK)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == PICK && res == Activity.RESULT_OK) data?.data?.let { setFile(it) }
    }

    private fun doPrint() {
        val uri = pdfUri ?: run { status.text = "Choose a PDF first."; return }
        val user = userField.text.toString().trim()
        if (user.isEmpty()) { status.text = "Enter your entry number first."; return }
        prefs().edit().putString("user", user).apply()

        val opts = Lpr.Options(
            copies = copies.text.toString().toIntOrNull() ?: 1,
            duplex = when (sides.selectedItemPosition) { 1 -> false; 2 -> true; else -> null },
            color = when (colour.selectedItemPosition) { 1 -> false; 2 -> true; else -> null },
            paper = if (paper.selectedItemPosition == 0) null else paper.selectedItem.toString(),
            dpi = if (dpi.selectedItemPosition == 0) null else dpi.selectedItem.toString().toInt()
        )
        val jobName = (nameOf(uri) ?: "CampusPrint").removeSuffix(".pdf")
        printBtn.isEnabled = false
        status.text = "Sending..."
        thread {
            val msg = try {
                val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                Lpr.send(user, jobName, bytes, opts)
                "Sent. Release it at any printer with your card or PIN."
            } catch (e: Lpr.PrintException) {
                "Failed: ${e.message}"
            } catch (e: Exception) {
                "Failed: ${e.message ?: "could not read the file"}"
            }
            runOnUiThread { status.text = msg; printBtn.isEnabled = true }
        }
    }

    private fun label(t: String) = TextView(this).apply {
        text = t; setPadding(0, (12 * resources.displayMetrics.density).toInt(), 0, 0)
    }

    private fun spinner(parent: LinearLayout, title: String, items: List<String>): Spinner {
        parent.addView(label(title))
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items)
        parent.addView(sp)
        return sp
    }
}
