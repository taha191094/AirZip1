package com.arzip.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.arzip.app.archive.ArchiveEngine
import com.arzip.app.archive.SelectedSource
import java.util.zip.Deflater
import java.io.File
import java.text.DecimalFormat
import java.util.Locale
import java.util.concurrent.Executors

/** Main screen and Android Storage Access Framework integration. */
class MainActivity : AppCompatActivity() {

    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var archiveEngine: ArchiveEngine
    private lateinit var contentRoot: LinearLayout
    private lateinit var selectedList: LinearLayout
    private lateinit var selectedSummary: TextView
    private lateinit var statusText: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var archiveNameInput: TextInputEditText
    private lateinit var compressionSpinner: Spinner
    private lateinit var createButton: MaterialButton
    private lateinit var extractButton: MaterialButton
    private lateinit var shareButton: MaterialButton
    private val selectedSources = mutableListOf<SelectedSource>()
    private var lastOutputUri: Uri? = null
    private var pendingArchiveUri: Uri? = null

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            persistReadPermission(uri)
            val name = displayName(uri) ?: "فایل"
            if (selectedSources.none { it.uri == uri }) {
                selectedSources.add(SelectedSource(uri, name, false))
            }
        }
        renderSelectedSources()
    }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistTreePermission(uri)
            val name = DocumentFile.fromTreeUri(this, uri)?.name ?: "پوشه"
            if (selectedSources.none { it.uri == uri }) {
                selectedSources.add(SelectedSource(uri, name, true))
            }
            renderSelectedSources()
        }
    }

    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) startCompression(uri)
    }

    private val pickArchive = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            persistReadPermission(uri)
            pendingArchiveUri = uri
            pickDestination.launch(null)
        }
    }

    private val pickDestination = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistTreePermission(uri)
            val archiveUri = pendingArchiveUri
            if (archiveUri != null) startExtraction(archiveUri, uri)
        } else {
            pendingArchiveUri = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cleanupStaleTemporaryFiles()
        archiveEngine = ArchiveEngine(applicationContext)
        window.statusBarColor = Color.rgb(11, 18, 32)
        window.navigationBarColor = Color.rgb(11, 18, 32)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildInterface()
    }

    private fun buildInterface() {
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(11, 18, 32))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val toolbar = TextView(this).apply {
            text = "آرزیپ  /  فشرده‌ساز فایل"
            textSize = 21f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
            setPadding(dp(22), dp(18), dp(22), dp(12))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        screen.addView(toolbar, LinearLayout.LayoutParams(-1, dp(68)))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }
        contentRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(contentRoot, ScrollView.LayoutParams(-1, -2))
        screen.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val hero = TextView(this).apply {
            text = "فایل‌هایت را مرتب، سبک و امن نگه دار.\nپردازش روی گوشی انجام می‌شود و برنامه فایل‌ها را به سرور ارسال نمی‌کند."
            textSize = 14f
            setTextColor(Color.rgb(184, 197, 213))
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(4), dp(4), dp(4), dp(18))
        }
        contentRoot.addView(hero)

        val sourceCard = card()
        val sourceContent = verticalContainer()
        sourceContent.addView(sectionTitle("۱. انتخاب فایل‌ها"))
        sourceContent.addView(bodyText("چند فایل یا یک پوشه را انتخاب کن. پوشه‌ها به‌صورت بازگشتی بررسی می‌شوند."))
        val sourceButtons = horizontalContainer()
        val addFilesButton = button("＋ افزودن فایل‌ها", false).apply {
            setOnClickListener { pickFiles.launch(arrayOf("*/*")) }
        }
        val addFolderButton = button("▣ افزودن پوشه", true).apply {
            setOnClickListener { pickFolder.launch(null) }
        }
        sourceButtons.addView(addFilesButton, weightedParams())
        sourceButtons.addView(addFolderButton, weightedParams())
        sourceContent.addView(sourceButtons)
        selectedSummary = bodyText("هنوز فایلی انتخاب نشده است.")
        selectedSummary.setPadding(0, dp(12), 0, dp(4))
        sourceContent.addView(selectedSummary)
        selectedList = verticalContainer()
        sourceContent.addView(selectedList)
        val clearButton = button("پاک‌کردن انتخاب‌ها", true).apply {
            setOnClickListener {
                selectedSources.clear()
                renderSelectedSources()
            }
        }
        sourceContent.addView(clearButton, LinearLayout.LayoutParams(-1, dp(46)))
        sourceCard.addView(sourceContent)
        contentRoot.addView(sourceCard, cardParams())

        val createCard = card()
        val createContent = verticalContainer()
        createContent.addView(sectionTitle("۲. ساخت فایل ZIP"))
        createContent.addView(bodyText("نام آرشیو و سطح فشرده‌سازی را انتخاب کن."))
        archiveNameInput = textInput("نام فایل خروجی", "my_archive.zip")
        createContent.addView(inputLayout("نام آرشیو", archiveNameInput))
        compressionSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("متعادل (پیشنهادی)", "فشرده‌سازی حداکثری", "سرعت بیشتر")
            )
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        createContent.addView(bodyText("سطح فشرده‌سازی"))
        createContent.addView(compressionSpinner, LinearLayout.LayoutParams(-1, dp(52)))
        createButton = button("ساخت و ذخیره ZIP", false).apply {
            setOnClickListener { requestCreateArchive() }
        }
        createContent.addView(createButton, LinearLayout.LayoutParams(-1, dp(54)))
        createCard.addView(createContent)
        contentRoot.addView(createCard, cardParams())

        val extractCard = card()
        val extractContent = verticalContainer()
        extractContent.addView(sectionTitle("۳. استخراج فایل ZIP"))
        extractContent.addView(bodyText("یک فایل ZIP استاندارد و بدون رمز انتخاب کن؛ سپس پوشه مقصد را مشخص کن."))
        extractButton = button("انتخاب ZIP و استخراج", false).apply {
            setOnClickListener {
                pickArchive.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            }
        }
        extractContent.addView(extractButton, LinearLayout.LayoutParams(-1, dp(54)))
        shareButton = button("اشتراک‌گذاری آخرین ZIP", true).apply {
            isEnabled = false
            setOnClickListener { shareLastArchive() }
        }
        extractContent.addView(shareButton, LinearLayout.LayoutParams(-1, dp(48)))
        extractCard.addView(extractContent)
        contentRoot.addView(extractCard, cardParams())

        val statusCard = card()
        val statusContent = verticalContainer()
        statusContent.addView(sectionTitle("وضعیت عملیات"))
        statusText = bodyText("آماده‌به‌کار؛ هیچ فایلی به اینترنت ارسال نمی‌شود.")
        statusContent.addView(statusText)
        progress = LinearProgressIndicator(this).apply {
            isIndeterminate = true
            visibility = View.GONE
            trackThickness = dp(5)
            setIndicatorColor(Color.rgb(117, 224, 193))
        }
        statusContent.addView(progress, LinearLayout.LayoutParams(-1, dp(7)))
        statusCard.addView(statusContent)
        contentRoot.addView(statusCard, cardParams())

        contentRoot.addView(bodyText("آرزیپ نسخه ۱.۰  •  فقط ZIP  •  بدون تبلیغات و بدون مجوز اینترنت"))
        ViewCompat.setOnApplyWindowInsetsListener(screen) { view, windowInsets ->
            val systemBars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            windowInsets
        }
        setContentView(screen)
        ViewCompat.requestApplyInsets(screen)
        renderSelectedSources()
    }

    private fun requestCreateArchive() {
        if (selectedSources.isEmpty()) {
            toast("ابتدا حداقل یک فایل یا پوشه انتخاب کن.")
            return
        }
        var name = archiveNameInput.text?.toString()?.trim().orEmpty()
        name = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(':', '_').replace('*', '_').replace('?', '_')
            .replace('"', '_').replace('<', '_').replace('>', '_').replace('|', '_')
            .filter { it >= ' ' && it != '\u007f' }
            .take(100)
        if (name.isBlank()) name = "my_archive"
        if (!name.lowercase(Locale.ROOT).endsWith(".zip")) name += ".zip"
        createDocument.launch(name)
    }

    private fun startCompression(destinationUri: Uri) {
        val currentSelections = selectedSources.toList()
        val level = when (compressionSpinner.selectedItemPosition) {
            1 -> Deflater.BEST_COMPRESSION
            2 -> Deflater.BEST_SPEED
            else -> Deflater.DEFAULT_COMPRESSION
        }
        setBusy(true, "در حال آماده‌سازی فایل‌ها…")
        worker.execute {
            var temporaryZip: File? = null
            try {
                val createdZip = archiveEngine.createZip(currentSelections, level) { done, total, label ->
                    postUi { statusText.text = "در حال فشرده‌سازی $done از $total: $label" }
                }
                temporaryZip = createdZip
                postUi { statusText.text = "در حال ذخیره ZIP در محل انتخاب‌شده…" }
                val outputSize = createdZip.length()
                val output = contentResolver.openOutputStream(destinationUri, "w")
                    ?: throw IllegalStateException("ساخت فایل مقصد ممکن نشد.")
                val copiedBytes = output.use { stream ->
                    createdZip.inputStream().use { input -> input.copyTo(stream, 64 * 1024) }
                }
                require(copiedBytes == outputSize) { "ذخیرهٔ فایل ZIP به‌طور کامل انجام نشد." }
                lastOutputUri = destinationUri
                postUi {
                    setBusy(false, "فایل ZIP با موفقیت ساخته شد. حجم خروجی: ${formatSize(outputSize)}")
                    shareButton.isEnabled = true
                    toast("فشرده‌سازی با موفقیت انجام شد.")
                }
            } catch (error: Exception) {
                postUi {
                    setBusy(false, userFriendlyError(error))
                    toast("ساخت ZIP ناموفق بود؛ فایل مقصد ممکن است ناقص باشد، آن را بررسی یا حذف کن.")
                }
            } finally {
                temporaryZip?.delete()
            }
        }
    }

    private fun startExtraction(archiveUri: Uri, destinationUri: Uri) {
        setBusy(true, "در حال بررسی آرشیو…")
        worker.execute {
            try {
                val count = archiveEngine.extractZip(archiveUri, destinationUri) { message ->
                    postUi { statusText.text = message }
                }
                postUi {
                    setBusy(false, "استخراج کامل شد؛ $count فایل در پوشه‌ای جدید ذخیره شد.")
                    toast("استخراج با موفقیت انجام شد.")
                }
            } catch (error: Exception) {
                postUi {
                    setBusy(false, userFriendlyError(error))
                    toast("استخراج انجام نشد؛ سلامت و سازگاری فایل ZIP را بررسی کن.")
                }
            } finally {
                pendingArchiveUri = null
            }
        }
    }

    private fun shareLastArchive() {
        val uri = lastOutputUri ?: return
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, "اشتراک‌گذاری فایل ZIP"))
    }

    private fun renderSelectedSources() {
        if (!::selectedList.isInitialized) return
        selectedList.removeAllViews()
        val count = selectedSources.size
        selectedSummary.text = if (count == 0) {
            "هنوز فایلی انتخاب نشده است."
        } else {
            "$count مورد انتخاب شده؛ پوشه‌ها هنگام فشرده‌سازی باز می‌شوند."
        }
        selectedSources.forEachIndexed { index, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(10), dp(5), dp(4), dp(5))
                setBackgroundColor(Color.rgb(26, 39, 54))
            }
            val label = TextView(this).apply {
                text = (if (item.isDirectory) "📁  " else "📄  ") + item.name
                textSize = 13f
                setTextColor(Color.WHITE)
                maxLines = 2
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            val remove = button("حذف", true).apply {
                textSize = 11f
                minWidth = dp(58)
                setPadding(dp(4), 0, dp(4), 0)
                setOnClickListener {
                    selectedSources.removeAt(index)
                    renderSelectedSources()
                }
            }
            row.addView(remove, LinearLayout.LayoutParams(dp(64), dp(38)))
            selectedList.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
    }

    private fun persistReadPermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Some document providers grant only temporary access; current operation can still proceed.
        }
    }

    private fun persistTreePermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // The provider may not offer persistable permissions.
        }
    }

    private fun displayName(uri: Uri): String? {
        val document = DocumentFile.fromSingleUri(this, uri)
        return document?.name ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun postUi(action: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) action()
        }
    }

    private fun cleanupStaleTemporaryFiles() {
        applicationContext.cacheDir.listFiles()
            ?.filter { it.name.startsWith("arzip_in_") || it.name.startsWith("arzip_out_") || it.name.startsWith("arzip_") }
            ?.forEach { it.deleteRecursively() }
    }

    private fun setBusy(busy: Boolean, message: String) {
        statusText.text = message
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        createButton.isEnabled = !busy
        extractButton.isEnabled = !busy
        shareButton.isEnabled = !busy && lastOutputUri != null
    }

    private fun userFriendlyError(error: Exception): String {
        val raw = error.message.orEmpty()
        return when {
            raw.contains("encrypted", ignoreCase = true) || raw.contains("encryption", ignoreCase = true) ->
                "این ZIP رمزگذاری شده یا از قابلیت پشتیبانی‌نشده‌ای استفاده می‌کند؛ نسخه فعلی فقط ZIP استاندارد بدون رمز را باز می‌کند."
            raw.contains("No space", ignoreCase = true) || raw.contains("space left", ignoreCase = true) ->
                "فضای خالی دستگاه کافی نیست."
            raw.isBlank() -> "عملیات انجام نشد؛ فایل یا دسترسی پوشه را بررسی کن."
            else -> raw.take(220)
        }
    }

    private fun card(): MaterialCardView = MaterialCardView(this).apply {
        radius = dp(22).toFloat()
        cardElevation = 0f
        strokeWidth = dp(1)
        strokeColor = Color.rgb(43, 61, 80)
        setCardBackgroundColor(Color.rgb(21, 30, 43))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun verticalContainer() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }

    private fun horizontalContainer() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 17f
        setTextColor(Color.WHITE)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(8))
    }

    private fun bodyText(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(Color.rgb(174, 190, 208))
        setLineSpacing(dp(3).toFloat(), 1f)
        setPadding(0, 0, 0, dp(10))
    }

    private fun button(value: String, outlined: Boolean): MaterialButton = MaterialButton(this).apply {
        text = value
        isAllCaps = false
        textSize = 13f
        cornerRadius = dp(15)
        insetTop = dp(3)
        insetBottom = dp(3)
        if (outlined) {
            setTextColor(Color.rgb(205, 220, 234))
            strokeColor = android.content.res.ColorStateList.valueOf(Color.rgb(65, 84, 105))
            strokeWidth = dp(1)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(27, 40, 56))
        } else {
            setTextColor(Color.rgb(5, 35, 29))
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(117, 224, 193))
        }
    }

    private fun textInput(hintText: String, placeholder: String) = TextInputEditText(this).apply {
        hint = placeholder
        textSize = 14f
        setSingleLine(true)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.rgb(126, 143, 162))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        contentDescription = hintText
    }

    private fun inputLayout(label: String, input: TextInputEditText): TextInputLayout = TextInputLayout(this).apply {
        hint = label
        boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        boxStrokeColor = Color.rgb(70, 91, 112)
        setBoxCornerRadii(dp(13).toFloat(), dp(13).toFloat(), dp(13).toFloat(), dp(13).toFloat())
        addView(input, ViewGroup.LayoutParams(-1, dp(54)))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun cardParams() = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = dp(14)
    }

    private fun weightedParams() = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
        marginStart = dp(4)
        marginEnd = dp(4)
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes بایت"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return "${DecimalFormat("0.##").format(value)} ${units[unit]}"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
