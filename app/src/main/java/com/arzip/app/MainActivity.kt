package com.arzip.app

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import androidx.core.view.WindowCompat
import androidx.documentfile.provider.DocumentFile
import com.arzip.app.archive.ArchiveEngine
import com.arzip.app.archive.SelectedSource
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.Deflater

/**
 * Main screen for ArZip.
 *
 * Archive operations run on a single background thread. Files are accessed only
 * through Android's Storage Access Framework; no broad storage permission is used.
 */
class MainActivity : AppCompatActivity() {

    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var archiveEngine: ArchiveEngine

    private lateinit var selectedList: LinearLayout
    private lateinit var selectedSummary: TextView
    private lateinit var statusText: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var archiveNameInput: TextInputEditText
    private lateinit var compressionSpinner: Spinner
    private lateinit var addFilesButton: MaterialButton
    private lateinit var addFolderButton: MaterialButton
    private lateinit var clearButton: MaterialButton
    private lateinit var createButton: MaterialButton
    private lateinit var extractButton: MaterialButton
    private lateinit var shareButton: MaterialButton

    private val selectedSources = mutableListOf<SelectedSource>()
    private var lastOutputUri: Uri? = null
    private var pendingArchiveUri: Uri? = null
    private var isBusy = false

    private val pickFiles =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            uris.forEach { uri ->
                persistReadPermission(uri)
                addSource(SelectedSource(uri, displayName(uri) ?: "فایل بدون نام", false))
            }
            renderSelectedSources()
            if (uris.isNotEmpty()) showMessage("${uris.size} فایل اضافه شد.")
        }

    private val pickFolder =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                persistTreePermission(uri)
                val name = DocumentFile.fromTreeUri(this, uri)?.name ?: "پوشه"
                addSource(SelectedSource(uri, name, true))
                renderSelectedSources()
                showMessage("پوشه به فهرست انتخاب‌ها اضافه شد.")
            }
        }

    private val createDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) startCompression(uri) else showMessage("ذخیره‌سازی لغو شد.")
        }

    private val pickArchive =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                persistReadPermission(uri)
                pendingArchiveUri = uri
                pickDestination.launch(null)
            }
        }

    private val pickDestination =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            val archiveUri = pendingArchiveUri
            pendingArchiveUri = null
            if (uri != null && archiveUri != null) {
                persistTreePermission(uri)
                startExtraction(archiveUri, uri)
            } else {
                showMessage("انتخاب پوشه مقصد لغو شد.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = Color.rgb(9, 15, 27)
        window.navigationBarColor = Color.rgb(9, 15, 27)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL

        archiveEngine = ArchiveEngine(applicationContext)
        cleanupStaleTemporaryFiles()
        buildInterface()
        restoreState(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList(STATE_SOURCE_URIS, ArrayList(selectedSources.map { it.uri.toString() }))
        outState.putStringArrayList(STATE_SOURCE_NAMES, ArrayList(selectedSources.map { it.name }))
        outState.putStringArrayList(
            STATE_SOURCE_TYPES,
            ArrayList(selectedSources.map { if (it.isDirectory) "directory" else "file" })
        )
        outState.putString(STATE_LAST_OUTPUT, lastOutputUri?.toString())
        outState.putString(STATE_PENDING_ARCHIVE, pendingArchiveUri?.toString())
        outState.putString(STATE_ARCHIVE_NAME, archiveNameInput.text?.toString())
        outState.putInt(STATE_COMPRESSION, compressionSpinner.selectedItemPosition)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        // Let any active archive operation finish its cleanup.
        worker.shutdown()
        super.onDestroy()
    }

    private fun buildInterface() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(COLOR_BACKGROUND)
        }
        page.addView(buildTopBar(), LinearLayout.LayoutParams(-1, dp(76)))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setPadding(dp(16), dp(4), dp(16), dp(30))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        content.addView(buildHero(), cardParams(bottom = 18))
        content.addView(buildSourceCard(), cardParams(bottom = 14))
        content.addView(buildCreateCard(), cardParams(bottom = 14))
        content.addView(buildExtractCard(), cardParams(bottom = 14))
        content.addView(buildStatusCard(), cardParams(bottom = 14))
        content.addView(buildPrivacyNote(), cardParams(bottom = 10))
        scroll.addView(content, ViewGroup.LayoutParams(-1, -2))
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(page)
        renderSelectedSources()
    }

    private fun buildTopBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(20), dp(10), dp(20), dp(8))
        }

        val mark = TextView(this).apply {
            text = "AZ"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(COLOR_BACKGROUND)
            background = roundedBackground(COLOR_ACCENT, 16)
        }
        bar.addView(mark, LinearLayout.LayoutParams(dp(46), dp(46)))

        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12), 0, 0, 0)
        }
        brand.addView(text("آرزیپ", 19f, COLOR_TEXT, true))
        brand.addView(text("مدیریت فایل‌های فشرده", 11f, COLOR_MUTED))
        bar.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))

        val privacy = TextView(this).apply {
            text = "●  آفلاین"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_ACCENT)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBackground(COLOR_ACCENT_SOFT, 30)
        }
        bar.addView(privacy)
        return bar
    }

    private fun buildHero(): View {
        val card = newCard(COLOR_PANEL_HERO)
        val column = verticalColumn(dp(22))
        column.addView(text("ساده، سریع و خصوصی", 12f, COLOR_ACCENT, true), bottomParams(12))
        column.addView(text("فایل‌هات رو مرتب کن.", 27f, COLOR_TEXT, true), bottomParams(8))
        column.addView(
            text(
                "فایل‌ها و پوشه‌ها را به ZIP تبدیل کن یا محتوای آرشیو را در محل دلخواهت استخراج کن.",
                14f,
                COLOR_MUTED
            ),
            bottomParams(18)
        )

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        chips.addView(infoChip("بدون اینترنت"))
        chips.addView(space(8))
        chips.addView(infoChip("بدون تبلیغات"))
        chips.addView(space(8))
        chips.addView(infoChip("انتخاب امن فایل"))
        column.addView(chips)
        card.addView(column)
        return card
    }

    private fun buildSourceCard(): View {
        val card = newCard()
        val column = verticalColumn(dp(18))
        column.addView(sectionTitle("۱", "انتخاب فایل‌ها"), bottomParams(10))
        column.addView(
            text("چند فایل یا یک پوشه را انتخاب کن. پوشه‌ها با ساختار داخلی‌شان به آرشیو اضافه می‌شوند.", 13f, COLOR_MUTED),
            bottomParams(14)
        )

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        addFilesButton = button("＋  افزودن فایل", true).apply {
            id = R.id.add_files_button
            setOnClickListener { if (!isBusy) pickFiles.launch(arrayOf("*/*")) }
        }
        addFolderButton = button("▣  افزودن پوشه", false).apply {
            id = R.id.add_folder_button
            setOnClickListener { if (!isBusy) pickFolder.launch(null) }
        }
        actions.addView(addFilesButton, LinearLayout.LayoutParams(0, dp(50), 1f))
        actions.addView(space(10))
        actions.addView(addFolderButton, LinearLayout.LayoutParams(0, dp(50), 1f))
        column.addView(actions, bottomParams(16))

        selectedSummary = text("هنوز موردی انتخاب نشده است.", 12f, COLOR_MUTED)
        selectedSummary.id = R.id.selected_summary
        column.addView(selectedSummary, bottomParams(8))

        selectedList = verticalColumn(0)
        column.addView(selectedList, bottomParams(8))

        clearButton = button("پاک‌کردن فهرست", false).apply {
            setOnClickListener {
                if (!isBusy) {
                    selectedSources.clear()
                    renderSelectedSources()
                }
            }
        }
        column.addView(clearButton, LinearLayout.LayoutParams(-1, dp(44)))
        card.addView(column)
        return card
    }

    private fun buildCreateCard(): View {
        val card = newCard()
        val column = verticalColumn(dp(18))
        column.addView(sectionTitle("۲", "ساخت فایل ZIP"), bottomParams(10))
        column.addView(
            text("برای آرشیو نام انتخاب کن و میزان فشرده‌سازی را مشخص کن.", 13f, COLOR_MUTED),
            bottomParams(14)
        )

        val nameLayout = TextInputLayout(this).apply {
            hint = "نام فایل خروجی"
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            boxBackgroundColor = COLOR_FIELD
            boxStrokeColor = COLOR_STROKE
            setHintTextColor(ColorStateList.valueOf(COLOR_MUTED))
            boxCornerRadiusTopStart = dp(14).toFloat()
            boxCornerRadiusTopEnd = dp(14).toFloat()
            boxCornerRadiusBottomStart = dp(14).toFloat()
            boxCornerRadiusBottomEnd = dp(14).toFloat()
        }
        archiveNameInput = TextInputEditText(this).apply {
            id = R.id.archive_name_input
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_MUTED)
            textSize = 14f
            setSingleLine(true)
            hint = "مثلاً documents"
            setPadding(dp(12), dp(15), dp(12), dp(15))
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        nameLayout.addView(archiveNameInput, ViewGroup.LayoutParams(-1, -2))
        column.addView(nameLayout, bottomParams(14))

        column.addView(text("سطح فشرده‌سازی", 12f, COLOR_MUTED, true), bottomParams(6))
        compressionSpinner = Spinner(this).apply {
            id = R.id.compression_spinner
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "متعادل — پیشنهاد آرزیپ",
                    "فشرده‌سازی بیشتر — سرعت کمتر",
                    "سرعت بیشتر — فشرده‌سازی کمتر"
                )
            )
            setPadding(dp(10), dp(6), dp(10), dp(6))
            backgroundTintList = ColorStateList.valueOf(COLOR_ACCENT)
        }
        column.addView(compressionSpinner, bottomParams(16))

        createButton = button("ساخت و ذخیره فایل ZIP", true).apply {
            id = R.id.create_zip_button
            setOnClickListener { requestCreateArchive() }
        }
        column.addView(createButton, LinearLayout.LayoutParams(-1, dp(54)))
        card.addView(column)
        return card
    }

    private fun buildExtractCard(): View {
        val card = newCard()
        val column = verticalColumn(dp(18))
        column.addView(sectionTitle("۳", "استخراج آرشیو"), bottomParams(10))
        column.addView(
            text("فایل ZIP را انتخاب کن و سپس پوشه مقصد را مشخص کن. فایل‌ها ابتدا بررسی می‌شوند و بعد ذخیره خواهند شد.", 13f, COLOR_MUTED),
            bottomParams(14)
        )

        extractButton = button("انتخاب ZIP و پوشه مقصد", true).apply {
            id = R.id.extract_zip_button
            setOnClickListener {
                if (!isBusy) {
                    pickArchive.launch(
                        arrayOf(
                            "application/zip",
                            "application/x-zip-compressed",
                            "application/octet-stream"
                        )
                    )
                }
            }
        }
        column.addView(extractButton, LinearLayout.LayoutParams(-1, dp(52)))

        shareButton = button("اشتراک‌گذاری آخرین ZIP", false).apply {
            id = R.id.share_zip_button
            isEnabled = false
            setOnClickListener { shareLastArchive() }
        }
        column.addView(
            shareButton,
            LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) }
        )

        card.addView(column)
        return card
    }

    private fun buildStatusCard(): View {
        val card = newCard(COLOR_PANEL_ALT)
        val column = verticalColumn(dp(18))
        column.addView(text("وضعیت عملیات", 16f, COLOR_TEXT, true), bottomParams(8))
        statusText = text("آماده‌به‌کار؛ هنوز عملیاتی انجام نشده است.", 13f, COLOR_MUTED)
        statusText.id = R.id.status_message
        statusText.minHeight = dp(42)
        column.addView(statusText, bottomParams(10))

        progress = LinearProgressIndicator(this).apply {
            id = R.id.operation_progress
            isIndeterminate = true
            visibility = View.GONE
            trackThickness = dp(5)
            setIndicatorColor(COLOR_ACCENT)
            trackColor = COLOR_STROKE
        }
        column.addView(progress, LinearLayout.LayoutParams(-1, dp(6)))
        card.addView(column)
        return card
    }

    private fun buildPrivacyNote(): View {
        val note = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundedBackground(COLOR_ACCENT_SOFT, 16)
        }
        note.addView(text("✓", 18f, COLOR_ACCENT, true), LinearLayout.LayoutParams(dp(30), -2))
        note.addView(
            text(
                "آرزیپ برای کار با فایل‌ها به اینترنت نیاز ندارد. دسترسی فقط به مواردی داده می‌شود که خودت انتخاب می‌کنی.",
                12f,
                COLOR_TEXT
            ),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        return note
    }

    private fun renderSelectedSources() {
        if (!::selectedList.isInitialized) return
        selectedList.removeAllViews()
        selectedSummary.text = when (selectedSources.size) {
            0 -> "هنوز موردی انتخاب نشده است."
            1 -> "۱ مورد انتخاب شده"
            else -> "${selectedSources.size} مورد انتخاب شده"
        }

        selectedSources.toList().forEach { source ->
            val row = MaterialCardView(this).apply {
                radius = dp(14).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = COLOR_STROKE
                setCardBackgroundColor(COLOR_ROW)
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(10), dp(6), dp(10), dp(6))
            }

            content.addView(
                text(if (source.isDirectory) "▣" else "▤", 18f, COLOR_ACCENT, true),
                LinearLayout.LayoutParams(dp(34), dp(38))
            )
            val details = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            details.addView(text(source.name, 12f, COLOR_TEXT, true).apply { maxLines = 2 })
            details.addView(text(if (source.isDirectory) "پوشه" else "فایل", 10f, COLOR_MUTED))
            content.addView(details, LinearLayout.LayoutParams(0, -2, 1f))

            val removeButton = button("حذف", false).apply {
                textSize = 11f
                minWidth = dp(56)
                setPadding(dp(4), 0, dp(4), 0)
                setOnClickListener {
                    if (!isBusy) {
                        selectedSources.removeAll { it.uri == source.uri }
                        renderSelectedSources()
                    }
                }
            }
            content.addView(removeButton, LinearLayout.LayoutParams(dp(62), dp(36)))
            row.addView(content)
            selectedList.addView(
                row,
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
            )
        }
        if (::clearButton.isInitialized) clearButton.isEnabled = !isBusy && selectedSources.isNotEmpty()
    }

    private fun requestCreateArchive() {
        if (isBusy) return
        if (selectedSources.isEmpty()) {
            showMessage("ابتدا حداقل یک فایل یا پوشه انتخاب کن.")
            return
        }
        createDocument.launch(ArchiveName.normalize(archiveNameInput.text?.toString().orEmpty()))
    }

    private fun startCompression(destinationUri: Uri) {
        if (isBusy) return
        val currentSelections = selectedSources.toList()
        if (currentSelections.isEmpty()) {
            showMessage("فهرست انتخاب‌ها خالی است.")
            return
        }

        val level = when (compressionSpinner.selectedItemPosition) {
            1 -> Deflater.BEST_COMPRESSION
            2 -> Deflater.BEST_SPEED
            else -> Deflater.DEFAULT_COMPRESSION
        }
        setBusy(true, "در حال آماده‌سازی فایل‌ها…", indeterminate = false)

        try {
            worker.execute {
                var temporaryZip: File? = null
                try {
                    val createdZip = archiveEngine.createZip(currentSelections, level) { done, total, label ->
                        postUi {
                            statusText.text = "فشرده‌سازی $done از $total: ${label.take(48)}"
                            val percent = if (total > 0) (done * 100 / total).coerceIn(0, 100) else 0
                            progress.setProgressCompat(percent, true)
                        }
                    }
                    temporaryZip = createdZip
                    postUi { statusText.text = "در حال ذخیره فایل ZIP…" }

                    val expectedBytes = createdZip.length()
                    val copiedBytes = contentResolver.openOutputStream(destinationUri, "w")?.use { output ->
                        createdZip.inputStream().buffered().use { input ->
                            input.copyTo(output, DEFAULT_BUFFER_SIZE)
                        }
                    } ?: throw IllegalStateException("ساخت فایل مقصد یا نوشتن در آن ممکن نشد.")

                    check(copiedBytes == expectedBytes) {
                        "ذخیره‌سازی کامل نشد؛ اندازه فایل نوشته‌شده با فایل اصلی برابر نیست."
                    }

                    postUi {
                        lastOutputUri = destinationUri
                        shareButton.isEnabled = true
                        setBusy(false, "فایل ZIP با موفقیت ذخیره شد. حجم: ${formatSize(expectedBytes)}")
                        showMessage("فشرده‌سازی با موفقیت انجام شد.")
                    }
                } catch (error: Exception) {
                    runCatching { DocumentFile.fromSingleUri(this, destinationUri)?.delete() }
                    postUi {
                        setBusy(false, userFriendlyError(error))
                        showMessage("ساخت ZIP انجام نشد. پیام وضعیت را بررسی کن.")
                    }
                } finally {
                    temporaryZip?.delete()
                }
            }
        } catch (error: Exception) {
            setBusy(false, userFriendlyError(error))
        }
    }

    private fun startExtraction(archiveUri: Uri, destinationUri: Uri) {
        if (isBusy) return
        setBusy(true, "در حال بررسی آرشیو و آماده‌سازی استخراج…", indeterminate = true)
        try {
            worker.execute {
                try {
                    val count = archiveEngine.extractZip(archiveUri, destinationUri) { message ->
                        postUi { statusText.text = message.take(180) }
                    }
                    postUi {
                        setBusy(false, "استخراج کامل شد؛ $count فایل در پوشه‌ای جدید ذخیره شد.")
                        showMessage("استخراج با موفقیت انجام شد.")
                    }
                } catch (error: Exception) {
                    postUi {
                        setBusy(false, userFriendlyError(error))
                        showMessage("استخراج انجام نشد. فایل ZIP یا دسترسی پوشه مقصد را بررسی کن.")
                    }
                }
            }
        } catch (error: Exception) {
            setBusy(false, userFriendlyError(error))
        }
    }

    private fun shareLastArchive() {
        if (isBusy) return
        val uri = lastOutputUri ?: run {
            showMessage("هنوز فایل ZIPای برای اشتراک‌گذاری ساخته نشده است.")
            return
        }

        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, "ArZip archive", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "اشتراک‌گذاری فایل ZIP"))
        } catch (error: Exception) {
            showMessage(userFriendlyError(error))
        }
    }

    private fun restoreState(state: Bundle?) {
        if (state == null) return
        val uris = state.getStringArrayList(STATE_SOURCE_URIS).orEmpty()
        val names = state.getStringArrayList(STATE_SOURCE_NAMES).orEmpty()
        val types = state.getStringArrayList(STATE_SOURCE_TYPES).orEmpty()

        uris.forEachIndexed { index, uriText ->
            val uri = runCatching { Uri.parse(uriText) }.getOrNull() ?: return@forEachIndexed
            selectedSources.add(
                SelectedSource(
                    uri,
                    names.getOrNull(index) ?: "فایل",
                    types.getOrNull(index) == "directory"
                )
            )
        }

        state.getString(STATE_LAST_OUTPUT)?.let { lastOutputUri = Uri.parse(it) }
        state.getString(STATE_PENDING_ARCHIVE)?.let { pendingArchiveUri = Uri.parse(it) }
        state.getString(STATE_ARCHIVE_NAME)?.let { archiveNameInput.setText(it) }
        compressionSpinner.setSelection(state.getInt(STATE_COMPRESSION, 0).coerceIn(0, 2))
        shareButton.isEnabled = lastOutputUri != null
        renderSelectedSources()
    }

    private fun addSource(source: SelectedSource) {
        if (selectedSources.none { it.uri == source.uri }) selectedSources.add(source)
    }

    private fun persistReadPermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Some document providers grant only temporary access.
        } catch (_: IllegalArgumentException) {
            // The provider did not return a persistable document URI.
        }
    }

    private fun persistTreePermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // The current selection can still be used while its temporary grant remains valid.
        } catch (_: IllegalArgumentException) {
            // The provider did not return a persistable tree URI.
        }
    }

    private fun displayName(uri: Uri): String? {
        return runCatching {
            DocumentFile.fromSingleUri(this, uri)?.name ?: uri.lastPathSegment?.substringAfterLast('/')
        }.getOrNull()
    }

    private fun setBusy(busy: Boolean, message: String, indeterminate: Boolean = true) {
        isBusy = busy
        statusText.text = message
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        progress.isIndeterminate = indeterminate
        if (busy && !indeterminate) progress.setProgressCompat(0, false)

        addFilesButton.isEnabled = !busy
        addFolderButton.isEnabled = !busy
        clearButton.isEnabled = !busy && selectedSources.isNotEmpty()
        createButton.isEnabled = !busy
        extractButton.isEnabled = !busy
        shareButton.isEnabled = !busy && lastOutputUri != null
        archiveNameInput.isEnabled = !busy
        compressionSpinner.isEnabled = !busy
    }

    private fun postUi(action: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) action()
        }
    }

    private fun cleanupStaleTemporaryFiles() {
        val cutoff = System.currentTimeMillis() - TEMP_FILE_MAX_AGE_MS
        applicationContext.cacheDir.listFiles()
            ?.filter {
                (it.name.startsWith("arzip_in_") ||
                    it.name.startsWith("arzip_out_") ||
                    it.name.startsWith("arzip_")) &&
                    it.lastModified() < cutoff
            }
            ?.forEach { it.deleteRecursively() }
    }

    private fun userFriendlyError(error: Exception): String {
        val raw = error.message.orEmpty()
        return when {
            error is SecurityException ->
                "دسترسی به فایل یا پوشه کافی نیست. دوباره آن را از انتخاب‌گر اندروید انتخاب کن."
            raw.contains("encrypted", ignoreCase = true) ||
                raw.contains("encryption", ignoreCase = true) ||
                raw.contains("رمز", ignoreCase = true) ->
                "این آرشیو رمزگذاری شده یا از روش پشتیبانی‌نشده‌ای استفاده می‌کند. نسخه فعلی ZIP استاندارد بدون رمز را پشتیبانی می‌کند."
            raw.contains("No space", ignoreCase = true) ||
                raw.contains("space left", ignoreCase = true) ||
                raw.contains("فضای", ignoreCase = true) ->
                "فضای خالی دستگاه کافی نیست."
            raw.isBlank() ->
                "عملیات انجام نشد. سلامت فایل و دسترسی پوشه را بررسی کن."
            else -> raw.take(220)
        }
    }

    private fun formatSize(bytes: Long): String {
        return when {
            bytes >= 1024L * 1024L * 1024L ->
                String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024L * 1024L ->
                String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L ->
                String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    private fun showMessage(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun newCard(color: Int = COLOR_PANEL): MaterialCardView {
        return MaterialCardView(this).apply {
            radius = dp(22).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = COLOR_STROKE
            setCardBackgroundColor(color)
            useCompatPadding = false
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
    }

    private fun verticalColumn(padding: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            if (padding > 0) setPadding(padding, padding, padding, padding)
        }
    }

    private fun sectionTitle(number: String, value: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val badge = TextView(this).apply {
            text = number
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(COLOR_BACKGROUND)
            background = roundedBackground(COLOR_ACCENT, 20)
        }
        row.addView(badge, LinearLayout.LayoutParams(dp(30), dp(30)))
        row.addView(
            text(value, 17f, COLOR_TEXT, true),
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) }
        )
        return row
    }

    private fun infoChip(value: String): View {
        return TextView(this).apply {
            text = value
            textSize = 10f
            setTextColor(COLOR_TEXT)
            setPadding(dp(9), dp(7), dp(9), dp(7))
            background = roundedBackground(COLOR_ROW, 30)
        }
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = true
            setLineSpacing(dp(2).toFloat(), 1f)
        }
    }

    private fun button(value: String, primary: Boolean): MaterialButton {
        return MaterialButton(this).apply {
            text = value
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            cornerRadius = dp(15)
            insetTop = 0
            insetBottom = 0
            minHeight = dp(44)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            if (primary) {
                setTextColor(COLOR_BACKGROUND)
                backgroundTintList = ColorStateList.valueOf(COLOR_ACCENT)
                rippleColor = ColorStateList.valueOf(Color.argb(35, 255, 255, 255))
            } else {
                setTextColor(COLOR_TEXT)
                backgroundTintList = ColorStateList.valueOf(COLOR_ROW)
                strokeColor = ColorStateList.valueOf(COLOR_STROKE)
                strokeWidth = dp(1)
            }
        }
    }

    private fun roundedBackground(color: Int, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }
    }

    private fun space(widthDp: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), 1)
        }
    }

    private fun cardParams(
        left: Int = 0,
        top: Int = 0,
        right: Int = 0,
        bottom: Int = 0
    ): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(left), dp(top), dp(right), dp(bottom))
        }
    }

    private fun bottomParams(bottom: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(bottom) }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density + 0.5f).toInt()
    }

    companion object {
        private const val STATE_SOURCE_URIS = "arzip.source.uris"
        private const val STATE_SOURCE_NAMES = "arzip.source.names"
        private const val STATE_SOURCE_TYPES = "arzip.source.types"
        private const val STATE_LAST_OUTPUT = "arzip.last.output"
        private const val STATE_PENDING_ARCHIVE = "arzip.pending.archive"
        private const val STATE_ARCHIVE_NAME = "arzip.archive.name"
        private const val STATE_COMPRESSION = "arzip.compression"
        private const val TEMP_FILE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

        private val COLOR_BACKGROUND = Color.rgb(9, 15, 27)
        private val COLOR_PANEL = Color.rgb(18, 28, 43)
        private val COLOR_PANEL_ALT = Color.rgb(20, 33, 48)
        private val COLOR_PANEL_HERO = Color.rgb(22, 43, 53)
        private val COLOR_ROW = Color.rgb(27, 40, 56)
        private val COLOR_FIELD = Color.rgb(13, 23, 36)
        private val COLOR_STROKE = Color.rgb(47, 67, 83)
        private val COLOR_TEXT = Color.rgb(239, 246, 250)
        private val COLOR_MUTED = Color.rgb(164, 183, 197)
        private val COLOR_ACCENT = Color.rgb(117, 224, 193)
        private val COLOR_ACCENT_SOFT = Color.rgb(22, 55, 55)
    }
}
