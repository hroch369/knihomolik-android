package cz.arhan.knihomolik

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.ViewGroup
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var text: EditText
    private lateinit var status: TextView
    private lateinit var speed: SeekBar
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("reader", MODE_PRIVATE) }
    private val pdfPicker = 1001
    private val imagePicker = 1002

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermission()
        buildUi()
        PDFBoxResourceLoader.init(applicationContext)
        text.setText(prefs.getString("book_text", "") ?: "")
    }

    // Programmatic UI keeps the first prototype simple to install and test.
    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 24, 22, 18); setBackgroundColor(0xFFF1F0E9.toInt()) }
        val title = TextView(this).apply { text = "🦉  Knihomolík"; textSize = 28f; setTextColor(0xFF263F59.toInt()); setPadding(0, 0, 0, 8) }
        val subtitle = TextView(this).apply { text = "Čtečka knih, PDF a fotografií. Předčítá i při zhasnutém displeji."; textSize = 15f; setTextColor(0xFF526174.toInt()) }
        root.addView(title); root.addView(subtitle)
        val fileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fileRow.addView(button("📕 Otevřít PDF") { pick(pdfPicker, "application/pdf") }, LinearLayout.LayoutParams(0, -2, 1f))
        fileRow.addView(button("📷 Fotografie") { pick(imagePicker, "image/*") }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(fileRow)
        text = EditText(this).apply { hint = "Text knihy se zobrazí zde…"; gravity = android.view.Gravity.TOP; textSize = 17f; minLines = 12; setPadding(14, 14, 14, 14); setBackgroundColor(0xFFFFFFFF.toInt()) }
        root.addView(text, LinearLayout.LayoutParams(-1, 0, 1f))
        val speedLabel = TextView(this).apply { text = "Rychlost čtení"; setTextColor(0xFF263F59.toInt()); textSize = 15f }
        root.addView(speedLabel)
        speed = SeekBar(this).apply { max = 13; progress = prefs.getInt("rate", 7) }
        root.addView(speed)
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(button("▶ Číst") { startReading() }, LinearLayout.LayoutParams(0, -2, 1f))
        row1.addView(button("⏸ Pauza") { command(ReaderService.ACTION_PAUSE) }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row1)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(button("Pokračovat") { command(ReaderService.ACTION_RESUME) }, LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(button("■ Zastavit") { command(ReaderService.ACTION_STOP) }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row2)
        status = TextView(this).apply { text = "Připraveno. Při čtení může displej zhasnout."; textSize = 13f; setTextColor(0xFF36735C.toInt()); setPadding(0, 12, 0, 0) }
        root.addView(status)
        setContentView(root)
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setTextColor(0xFF263F59.toInt()); setOnClickListener { action() }
    }

    private fun pick(code: Int, mime: String) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = mime; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
        startActivityForResult(i, code)
    }

    @Deprecated("Using activity result for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        status.text = "Načítám soubor…"
        worker.execute {
            try {
                val result = if (requestCode == pdfPicker) readPdf(uri) else readImage(uri)
                runOnUiThread { text.setText(result); prefs.edit().putString("book_text", result).apply(); status.text = "Načteno ${result.length} znaků. Zkontroluj text a spusť čtení." }
            } catch (e: Exception) { runOnUiThread { status.text = "Načtení se nezdařilo: ${e.message}" } }
        }
    }

    private fun readPdf(uri: Uri): String {
    val pfd = contentResolver.openFileDescriptor(uri, "r")
        ?: error("PDF nelze otevřít")

    pfd.use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            val recognizer = TextRecognition.getClient(
                TextRecognizerOptions.DEFAULT_OPTIONS
            )
            val pages = ArrayList<String>()

            try {
                val input = contentResolver.openInputStream(uri)
                    ?: error("PDF nelze přečíst")

                PDDocument.load(input).use { doc ->
                    for (i in 0 until renderer.pageCount) {
                        val stripper = PDFTextStripper().apply {
                            startPage = i + 1
                            endPage = i + 1
                        }

                        var pageText = stripper.getText(doc).trim()

                        if (pageText.length < 35) {
                            renderer.openPage(i).use { page ->
                                val scale = (1800f / page.width)
                                    .coerceAtMost(2.5f)

                                val bitmap = Bitmap.createBitmap(
                                    (page.width * scale).toInt(),
                                    (page.height * scale).toInt(),
                                    Bitmap.Config.ARGB_8888
                                )

                                try {
                                    page.render(
                                        bitmap,
                                        null,
                                        null,
                                        PdfRenderer.Page.RENDER_MODE_FOR_PRINT
                                    )

                                    pageText = Tasks.await(
                                        recognizer.process(
                                            InputImage.fromBitmap(bitmap, 0)
                                        )
                                    ).text.trim()
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                        }

                        pages.add("--- STRÁNKA ${i + 1} ---\n$pageText")
                    }
                }
            } finally {
                recognizer.close()
            }

            return pages.joinToString("\n\n")
        }
    }
}
                        }
                        pages.add("--- STRÁNKA ${i + 1} ---\n$pageText")
                    }
                }
                recognizer.close()
                return pages.joinToString("\n\n")
            }
        }
    }

    private fun readImage(uri: Uri): String {
    val image = InputImage.fromFilePath(this, uri)
    val recognizer = TextRecognition.getClient(
        TextRecognizerOptions.DEFAULT_OPTIONS
    )

    return try {
        Tasks.await(recognizer.process(image)).text
    } finally {
        recognizer.close()
    }
}

    private fun startReading() {
        val value = text.text.toString()
        if (value.isBlank()) { status.text = "Nejdříve načti PDF, fotografii nebo vlož text."; return }
        prefs.edit().putString("book_text", value).putInt("rate", speed.progress).apply()
        val i = Intent(this, ReaderService::class.java).apply { action = ReaderService.ACTION_START; putExtra(ReaderService.EXTRA_TEXT, value); putExtra(ReaderService.EXTRA_RATE, rateValue()) }
        ContextCompat.startForegroundService(this, i)
        status.text = "Čtení běží na pozadí. Můžeš zhasnout displej; ovládání najdeš také v oznámení."
    }

    private fun rateValue() = 0.65f + speed.progress * 0.05f
    private fun command(action: String) {
        val i = Intent(this, ReaderService::class.java).setAction(action).putExtra(ReaderService.EXTRA_RATE, rateValue())
        ContextCompat.startForegroundService(this, i)
        status.text = when (action) { ReaderService.ACTION_PAUSE -> "Pozastaveno. Pozice zůstává uložená."; ReaderService.ACTION_STOP -> "Zastaveno. Pozice byla vrácena na začátek."; else -> "Pokračuji od uloženého místa…" }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 55)
    }
}
