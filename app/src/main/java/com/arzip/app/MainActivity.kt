package com.arzip.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.database.Cursor
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.documentfile.provider.DocumentFile
import com.arzip.app.archive.ArchiveEngine
import com.arzip.app.archive.ArchivePathPolicy
import com.arzip.app.archive.ArchiveSink
import com.arzip.app.archive.ArchiveSource
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var compressButton: Button
    private lateinit var extractButton: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView
    private var pendingSourceUris: List<Uri> = emptyList()
    private var pendingZipUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "آرزیپ"
        window.configureSystemBars()
        buildScreen()
        showStatus("آماده‌ایم. یکی از عملیات‌ها را انتخاب کن.", false)
    }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(BACKGROUND)
            setPadding(dp(20), dp(14), dp(20), dp(20))
        }
        val initialLeft = page.paddingLeft
        val initialTop = page.paddingTop
        val initialRight = page.paddingRight
        val initialBottom = page.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(page) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                initialLeft + bars.left, initialTop + bars.top,
                initialRight + bars.right, initialBottom + bars.bottom
            )
            insets
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val mark = TextView(this).apply {
            text = "ZIP"
            textSize = 15f
            setTextColor(BACKGROUND)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rounded(ACCENT, dp(17).toFloat())
        }
        header.addView(mark, LinearLayout.LayoutParams(dp(58), dp(58)))
        val brandCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12), 0, 0, 0)
        }
        brandCopy.addView(makeText("آرزیپ", 26f, TEXT_PRIMARY, true))
        brandCopy.addView(makeText("مدیریت ساده و امن فایل‌های فشرده", 12f, TEXT_MUTED, false))
        header.addView(brandCopy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(header, bottomMargin(dp(24)))

        val intro = makePanel()
        intro.addView(makeText("فایل‌هایت را مرتب کن", 21f, TEXT_PRIMARY, true))
        intro.addView(makeText(
            "چند فایل را به یک ZIP تبدیل کن یا محتوای یک آرشیو را در پوشه‌ای که انتخاب می‌کنی استخراج کن.",
            14f, TEXT_MUTED, false
        ), topMargin(dp(8)))
        content.addView(intro, bottomMargin(dp(18)))

        val compressPanel = makePanel()
        compressPanel.addView(makeText("ساخت آرشیو فشرده", 17f, TEXT_PRIMARY, true))
        compressPanel.addView(makeText(
            "یک یا چند فایل را انتخاب کن و محل ذخیره فایل ZIP را مشخص کن.",
            13f, TEXT_MUTED, false
        ), topMargin(dp(6)))
        compressButton = makeActionButton(
            R.id.action_compress, "انتخاب فایل‌ها و ساخت ZIP", ACCENT, BACKGROUND
        ) { chooseFilesToCompress() }
        compressPanel.addView(compressButton, topMargin(dp(14)))
        content.addView(compressPanel, bottomMargin(dp(14)))

        val extractPanel = makePanel()
        extractPanel.addView(makeText("استخراج آرشیو", 17f, TEXT_PRIMARY, true))
        extractPanel.addView(makeText(
            "فایل ZIP را انتخاب کن و سپس پوشه مقصد را مشخص کن.",
            13f, TEXT_MUTED, false
        ), topMargin(dp(6)))
        extractButton = makeActionButton(
            R.id.action_extract, "انتخاب ZIP و استخراج", SECONDARY, TEXT_PRIMARY
        ) { chooseZipToExtract() }
        extractPanel.addView(extractButton, topMargin(dp(14)))
        content.addView(extractPanel, bottomMargin(dp(18)))

        val statusPanel = makePanel()
        val statusHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusHeader.addView(makeText("وضعیت عملیات", 14f, TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        progressBar = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(ACCENT)
            visibility = View.GONE
        }
        statusHeader.addView(progressBar, LinearLayout.LayoutParams(dp(24), dp(24)))
        statusPanel.addView(statusHeader)
        statusText = makeText("آماده", 13f, TEXT_MUTED, false)
        statusText.setLineSpacing(dp(3).toFloat(), 1f)
        statusPanel.addView(statusText, topMargin(dp(10)))
        content.addView(statusPanel, bottomMargin(dp(18)))

        val privacy = makeText(
            "حریم خصوصی: فایل‌ها روی همین دستگاه پردازش می‌شوند و به سروری ارسال نمی‌شوند. برای دسترسی، فقط فایل یا پوشه موردنظر را از پنجره اندروید انتخاب کن.",
            11f, TEXT_MUTED, false
        )
        privacy.gravity = Gravity.CENTER
        privacy.setPadding(dp(8), dp(4), dp(8), dp(8))
        content.addView(privacy, bottomMargin(dp(8)))

        scroll.addView(content, ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        page.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        setContentView(page)
    }

    private fun chooseFilesToCompress() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        launchPicker(intent, REQUEST_COMPRESS_FILES)
    }

    private fun chooseZipToExtract() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/zip", "application/x-zip-compressed", "application/octet-stream"
            ))
        }
        launchPicker(intent, REQUEST_EXTRACT_ZIP)
    }

    private fun chooseDestinationForZip() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "ArZip_${timestamp()}.zip")
        }
        launchPicker(intent, REQUEST_CREATE_ZIP)
    }

    private fun chooseDestinationFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        launchPicker(intent, REQUEST_DESTINATION_FOLDER)
    }

    private fun launchPicker(intent: Intent, requestCode: Int) {
        try {
            startActivityForResult(intent, requestCode)
        } catch (_: ActivityNotFoundException) {
            showStatus("مدیر فایل مناسبی روی گوشی پیدا نشد. یک برنامه مدیریت فایل نصب یا فعال کن.", true)
        } catch (error: Exception) {
            showStatus("باز کردن انتخاب‌گر فایل ممکن نشد: ${error.localizedMessage ?: "خطای نامشخص"}", true)
        }
    }

    @Deprecated("Uses the platform document picker for broad Android compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) {
            showStatus("عملیات لغو شد.", false)
            return
        }
        when (requestCode) {
            REQUEST_COMPRESS_FILES -> {
                val selected = collectSelectedUris(data)
                if (selected.isEmpty()) {
                    showStatus("فایلی انتخاب نشد.", true)
                } else {
                    pendingSourceUris = selected
                    chooseDestinationForZip()
                }
            }
            REQUEST_CREATE_ZIP -> {
                val destination = data.data
                val sources = pendingSourceUris
                pendingSourceUris = emptyList()
                if (destination == null || sources.isEmpty()) {
                    showStatus("فایل مقصد یا فایل‌های ورودی مشخص نشدند.", true)
                } else {
                    compressTo(destination, sources)
                }
            }
            REQUEST_EXTRACT_ZIP -> {
                val zipUri = data.data
                if (zipUri == null) {
                    showStatus("فایل ZIP انتخاب نشد.", true)
                } else if (!looksLikeZip(zipUri)) {
                    showStatus("فایل انتخاب‌شده پسوند یا نوع ZIP ندارد.", true)
                } else {
                    pendingZipUri = zipUri
                    chooseDestinationFolder()
                }
            }
            REQUEST_DESTINATION_FOLDER -> {
                val folderUri = data.data
                val zipUri = pendingZipUri
                pendingZipUri = null
                if (folderUri == null || zipUri == null) {
                    showStatus("فایل ZIP یا پوشه مقصد مشخص نشد.", true)
                } else {
                    keepFolderPermission(folderUri, data.flags)
                    extractTo(zipUri, folderUri)
                }
            }
        }
    }

    private fun collectSelectedUris(data: Intent): List<Uri> {
        val results = linkedSetOf<Uri>()
        data.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) clip.getItemAt(index).uri?.let(results::add)
        }
        data.data?.let(results::add)
        return results.toList()
    }

    private fun compressTo(destination: Uri, sources: List<Uri>) {
        runArchiveTask("در حال آماده‌سازی فایل ZIP...") {
            val archiveSources = sources.map { sourceUri ->
                ArchiveSource(queryDisplayName(sourceUri)) {
                    contentResolver.openInputStream(sourceUri)
                        ?: throw IOException("خواندن یکی از فایل‌های انتخاب‌شده ممکن نیست.")
                }
            }
            val output = contentResolver.openOutputStream(destination, "w")
                ?: throw IOException("ساخت فایل مقصد ممکن نیست.")
            try {
                ArchiveEngine.createZip(archiveSources, output) { completed, total, currentName ->
                    postProgress("در حال فشرده‌سازی $completed از $total: $currentName")
                }
            } catch (error: Exception) {
                try {
                    DocumentsContract.deleteDocument(contentResolver, destination)
                } catch (_: Exception) {
                    // Some document providers do not support deleting a partially written item.
                }
                throw error
            }
            "فایل ZIP با موفقیت ساخته شد."
        }
    }

    private fun extractTo(zipUri: Uri, destinationTreeUri: Uri) {
        runArchiveTask("در حال آماده‌سازی استخراج...") {
            val input = contentResolver.openInputStream(zipUri)
                ?: throw IOException("خواندن فایل ZIP ممکن نیست.")
            val sink = SafDocumentSink(this, destinationTreeUri)
            val summary = ArchiveEngine.extractZip(input, sink) { count, name ->
                postProgress("در حال استخراج مورد $count: $name")
            }
            "استخراج تمام شد: ${summary.filesWritten} فایل، ${summary.directoriesCreated} پوشه، ${summary.skippedEntries} مورد ردشده."
        }
    }

    private fun runArchiveTask(startMessage: String, task: () -> String) {
        setBusy(true, startMessage, false)
        worker.execute {
            try {
                val result = task()
                mainHandler.post { setBusy(false, result, false) }
            } catch (error: Exception) {
                val message = when (error) {
                    is SecurityException -> "دسترسی به فایل یا پوشه داده نشد."
                    is java.util.zip.ZipException -> "فایل ZIP خراب است یا قالب آن پشتیبانی نمی‌شود."
                    else -> error.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "خطای نامشخص هنگام انجام عملیات."
                }
                mainHandler.post { setBusy(false, "عملیات انجام نشد: $message", true) }
            }
        }
    }

    private fun postProgress(message: String) {
        mainHandler.post { showStatus(message, false) }
    }

    private fun setBusy(busy: Boolean, message: String, isError: Boolean) {
        compressButton.isEnabled = !busy
        extractButton.isEnabled = !busy
        compressButton.alpha = if (busy) 0.55f else 1f
        extractButton.alpha = if (busy) 0.55f else 1f
        progressBar.visibility = if (busy) View.VISIBLE else View.GONE
        showStatus(message, isError)
    }

    private fun showStatus(message: String, isError: Boolean) {
        if (!::statusText.isInitialized) return
        statusText.text = message
        statusText.setTextColor(if (isError) ERROR else TEXT_MUTED)
    }

    private fun queryDisplayName(uri: Uri): String {
        var cursor: Cursor? = null
        return try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor != null && cursor.moveToFirst()) {
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0) cursor.getString(column)?.takeIf { it.isNotBlank() } ?: "file"
                else "file"
            } else {
                uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "file"
            }
        } catch (_: Exception) {
            "file"
        } finally {
            cursor?.close()
        }
    }

    private fun looksLikeZip(uri: Uri): Boolean {
        val name = queryDisplayName(uri).lowercase(Locale.ROOT)
        val mime = contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
        return name.endsWith(".zip") ||
            mime == "application/zip" ||
            mime == "application/x-zip-compressed"
    }

    private fun keepFolderPermission(uri: Uri, returnedFlags: Int) {
        val permissions = returnedFlags and (
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        try {
            contentResolver.takePersistableUriPermission(uri, permissions)
        } catch (_: SecurityException) {
            // The temporary grant remains valid for this operation.
        } catch (_: IllegalArgumentException) {
            // Some providers do not offer persistable grants.
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun makePanel(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = rounded(PANEL, dp(18).toFloat(), STROKE)
    }

    private fun makeText(value: String, size: Float, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.RIGHT
            textDirection = View.TEXT_DIRECTION_RTL
            includeFontPadding = true
        }

    private fun makeActionButton(
        id: Int,
        label: String,
        backgroundColor: Int,
        foregroundColor: Int,
        action: () -> Unit
    ): Button = Button(this).apply {
        this.id = id
        text = label
        isAllCaps = false
        textSize = 14f
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setTextColor(foregroundColor)
        minHeight = dp(56)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = rounded(backgroundColor, dp(14).toFloat())
        stateListAnimator = null
        setOnClickListener { action() }
    }

    private fun rounded(color: Int, radius: Float, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
            strokeColor?.let { setStroke(dp(1), it) }
        }

    private fun bottomMargin(value: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = value }

    private fun topMargin(value: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = value }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (isFinishing) worker.shutdownNow()
        super.onDestroy()
    }

    private fun Window.configureSystemBars() {
        statusBarColor = Color.TRANSPARENT
        navigationBarColor = Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            isNavigationBarContrastEnforced = false
            isStatusBarContrastEnforced = false
        }
    }

    private class SafDocumentSink(context: Context, treeUri: Uri) : ArchiveSink {
        private val resolver = context.contentResolver
        private val root: DocumentFile = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("پوشه مقصد قابل دسترسی نیست.")

        override fun createDirectory(relativePath: String) {
            val safePath = ArchivePathPolicy.safeEntryPath(relativePath)
                ?: throw IOException("نام پوشه داخل آرشیو معتبر نیست.")
            ensureDirectoryPath(safePath.split('/'))
        }

        override fun openFile(relativePath: String): OutputStream {
            val safePath = ArchivePathPolicy.safeEntryPath(relativePath)
                ?: throw IOException("نام فایل داخل آرشیو معتبر نیست.")
            val segments = safePath.split('/')
            val parent = ensureDirectoryPath(segments.dropLast(1))
            val uniqueName = ArchivePathPolicy.uniqueFileName(segments.last()) {
                parent.findFile(it) != null
            }
            val created = parent.createFile("application/octet-stream", uniqueName)
                ?: throw IOException("ساخت فایل «$uniqueName» در پوشه مقصد ممکن نیست.")
            return resolver.openOutputStream(created.uri, "w")
                ?: throw IOException("نوشتن فایل «$uniqueName» ممکن نیست.")
        }

        private fun ensureDirectoryPath(segments: List<String>): DocumentFile {
            var current = root
            for (segment in segments) {
                if (segment.isBlank()) continue
                val existing = current.findFile(segment)
                current = when {
                    existing == null -> current.createDirectory(segment)
                        ?: throw IOException("ساخت پوشه «$segment» ممکن نیست.")
                    existing.isDirectory -> existing
                    else -> throw IOException("نام پوشه با یک فایل هم‌نام تداخل دارد: $segment")
                }
            }
            return current
        }
    }

    companion object {
        private const val REQUEST_COMPRESS_FILES = 1001
        private const val REQUEST_CREATE_ZIP = 1002
        private const val REQUEST_EXTRACT_ZIP = 1003
        private const val REQUEST_DESTINATION_FOLDER = 1004
        private val BACKGROUND = Color.rgb(8, 17, 29)
        private val PANEL = Color.rgb(17, 31, 47)
        private val STROKE = Color.rgb(39, 59, 78)
        private val ACCENT = Color.rgb(98, 230, 181)
        private val SECONDARY = Color.rgb(35, 57, 79)
        private val TEXT_PRIMARY = Color.rgb(241, 247, 250)
        private val TEXT_MUTED = Color.rgb(170, 186, 199)
        private val ERROR = Color.rgb(255, 135, 135)
    }
}
