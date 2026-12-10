package com.arzip.app

import android.app.Activity
import android.annotation.SuppressLint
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
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.documentfile.provider.DocumentFile
import com.arzip.app.archive.ArchiveEngine
import com.arzip.app.archive.ArchiveFormat
import com.arzip.app.archive.ArchivePathPolicy
import com.arzip.app.archive.ArchiveProgress
import com.arzip.app.archive.ArchiveSink
import com.arzip.app.archive.ArchiveSource
import com.arzip.app.archive.CompressionLevel
import com.arzip.app.image.ImageOptimizer
import com.arzip.app.image.ImageOptions
import com.arzip.app.image.ImageOutputFormat
import com.arzip.app.pdf.PdfOptimizer
import com.arzip.app.media.MediaInfo
import com.arzip.app.media.MediaCompressionOptions
import com.arzip.app.media.MediaCompressionPlan
import com.arzip.app.media.MediaCompressionPlanner
import com.arzip.app.media.MediaOptimizer
import com.arzip.app.media.MediaQuality
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.LinkedHashSet
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future

@SuppressLint("SetTextI18n")
@OptIn(UnstableApi::class)
class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val sources = mutableListOf<ArchiveSource>()
    private val sourceKeys = LinkedHashSet<String>()
    private val imageUris = mutableListOf<Uri>()
    private var pendingImageUris: List<Uri> = emptyList()
    private var imageQuality = 80
    private var imageMaxDimension = 1920
    private var imageOutputFormat = ImageOutputFormat.WEBP

    private lateinit var addFiles: Button
    private lateinit var addFolder: Button
    private lateinit var createButton: Button
    private lateinit var extractButton: Button
    private lateinit var clearButton: Button
    private lateinit var cancelButton: Button
    private lateinit var formatSpinner: Spinner
    private lateinit var levelSpinner: Spinner
    private lateinit var summary: TextView
    private lateinit var fileList: TextView
    private lateinit var status: TextView
    private lateinit var progressText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var imagePickButton: Button
    private lateinit var imageOptimizeButton: Button
    private lateinit var imageSummary: TextView
    private lateinit var imageQualitySpinner: Spinner
    private lateinit var imageTargetSizeInput: EditText
    private lateinit var imageSizeSpinner: Spinner
    private lateinit var imageFormatSpinner: Spinner
    private lateinit var pdfPickButton: Button
    private lateinit var pdfOptimizeButton: Button
    private lateinit var pdfSummary: TextView
    private val pdfUris = mutableListOf<Uri>()
    private var pendingPdfUris: List<Uri> = emptyList()
    private lateinit var mediaPickButton: Button
    private lateinit var mediaCompressButton: Button
    private lateinit var mediaSummary: TextView
    private lateinit var mediaQualitySpinner: Spinner
    private lateinit var mediaResolutionSpinner: Spinner
    private lateinit var mediaTargetSizeInput: EditText
    private var mediaUri: Uri? = null
    private var mediaInfo: MediaInfo? = null
    private var mediaQuality = MediaQuality.BALANCED
    private var mediaTargetHeight = 720
    private var activeTransformer: Transformer? = null
    private var mediaProgressRunnable: Runnable? = null
    private var mediaTempFile: File? = null
    private var mediaOutputUri: Uri? = null
    private var mediaOperationToken = 0L

    private var format = ArchiveFormat.ZIP
    private var level = CompressionLevel.BALANCED
    private var pendingFormat = ArchiveFormat.ZIP
    private var pendingArchive: Uri? = null
    private var activeTask: Future<*>? = null
    private var busy = false
    private var uiDestroyed = false

    private val formats = listOf(
        ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR,
        ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ,
        ArchiveFormat.GZIP, ArchiveFormat.BZIP2, ArchiveFormat.XZ
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.configureBars()
        buildUi()
        refreshSources()
        showStatus("آماده‌ایم؛ فایل یا پوشه اضافه کن.", false)
        handleIncomingShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShare(intent)
    }

    private fun handleIncomingShare(incoming: Intent?) {
        when (incoming?.action) {
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> addFiles(incoming)
        }
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(BG)
            setPadding(dp(18), dp(12), dp(18), dp(20))
        }
        val left = page.paddingLeft
        val top = page.paddingTop
        val right = page.paddingRight
        val bottom = page.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(page) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
            insets
        }

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mark = makeText("AR", 16f, BG, true).apply {
            gravity = Gravity.CENTER
            background = rounded(ACCENT, dp(17).toFloat())
        }
        header.addView(mark, LinearLayout.LayoutParams(dp(54), dp(54)))
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        brand.addView(makeText("آرزیپ استودیو", 25f, WHITE, true))
        brand.addView(makeText("فشرده‌سازی و بهینه‌سازی فایل‌ها", 12f, MUTED, false))
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(header, marginBottom(dp(16)))

        val hero = panel()
        hero.addView(makeText("هر فایل، قالب مناسب خودش", 21f, WHITE, true))
        hero.addView(makeText(
            "چند فایل یا یک پوشه کامل را با حفظ ساختار فشرده کن؛ یا آرشیوها را امن استخراج کن.",
            13f, MUTED, false
        ), marginTop(dp(8)))
        hero.addView(makeText(
            "ZIP · 7Z · TAR · TAR.GZ · TAR.BZ2 · TAR.XZ · GZIP · BZIP2 · XZ",
            11f, ACCENT, true
        ), marginTop(dp(10)))
        body.addView(hero, marginBottom(dp(12)))

        // Dedicated image workflow: re-encodes pixels instead of merely archiving the source.
        val imagePanel = panel()
        imagePanel.addView(makeText("بهینه‌سازی هوشمند تصاویر", 18f, WHITE, true))
        imagePanel.addView(makeText(
            "کاهش حجم واقعی عکس با تغییر اندازه و بازفشرده‌سازی؛ می‌توانی سقف حجم هر تصویر را هم تعیین کنی.",
            12f, MUTED, false
        ), marginTop(dp(7)))
        imagePickButton = button(View.generateViewId(), "انتخاب چند تصویر", ACCENT, BG) { pickImageFiles() }
        imagePanel.addView(imagePickButton, marginTop(dp(12)))
        imageSummary = makeText("هنوز تصویری انتخاب نشده است.", 12f, MUTED, true)
        imagePanel.addView(imageSummary, marginTop(dp(9)))
        imagePanel.addView(makeText("کیفیت خروجی", 12f, MUTED, true), marginTop(dp(10)))
        imageQualitySpinner = Spinner(this).apply {
            adapter = adapter(listOf("۵۵٪ · حجم کمتر", "۷۰٪ · متعادل", "۸۰٪ · باکیفیت", "۹۰٪ · کیفیت بیشتر", "۹۵٪ · نزدیک به اصل"))
            setSelection(2)
        }
        imagePanel.addView(imageQualitySpinner, marginTop(dp(3)))
        imagePanel.addView(makeText("حداکثر حجم هر تصویر (KB، اختیاری)", 12f, MUTED, true), marginTop(dp(10)))
        imageTargetSizeInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            textSize = 14f
            setTextColor(WHITE)
            setHintTextColor(MUTED)
            hint = "مثلاً ۲۰۰؛ خالی = بدون محدودیت"
            background = rounded(SECONDARY, dp(12).toFloat(), STROKE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        imagePanel.addView(imageTargetSizeInput, marginTop(dp(4)))
        imagePanel.addView(makeText("حداکثر ضلع تصویر", 12f, MUTED, true), marginTop(dp(8)))
        imageSizeSpinner = Spinner(this).apply {
            adapter = adapter(listOf("۱۲۸۰ پیکسل · مناسب وب", "۱۹۲۰ پیکسل · Full HD", "۲۵۶۰ پیکسل · کیفیت بالا", "۳۸۴۰ پیکسل · 4K"))
            setSelection(1)
        }
        imagePanel.addView(imageSizeSpinner, marginTop(dp(3)))
        imagePanel.addView(makeText("فرمت خروجی", 12f, MUTED, true), marginTop(dp(8)))
        imageFormatSpinner = Spinner(this).apply {
            adapter = adapter(listOf("WebP · حجم کمتر", "JPEG · سازگاری گسترده", "PNG · بدون افت کیفیت"))
            setSelection(0)
        }
        imagePanel.addView(imageFormatSpinner, marginTop(dp(3)))
        imagePanel.addView(makeText(
            "بازفشرده‌سازی، اطلاعات EXIF از جمله GPS را حذف می‌کند؛ جهت عکس حفظ می‌شود. PNG بدون افت است اما ممکن است کوچک‌تر نشود. GIF متحرک به فریم ثابت تبدیل می‌شود.",
            11f, WARNING, false
        ), marginTop(dp(8)))
        imageOptimizeButton = button(View.generateViewId(), "بهینه‌سازی و ذخیره تصاویر", SECONDARY, WHITE) {
            optimizeSelectedImages()
        }.apply { isEnabled = false }
        imagePanel.addView(imageOptimizeButton, marginTop(dp(12)))
        imageQualitySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                imageQuality = listOf(55, 70, 80, 90, 95)[position]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        imageSizeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                imageMaxDimension = listOf(1280, 1920, 2560, 3840)[position]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        imageFormatSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                imageOutputFormat = listOf(
                    ImageOutputFormat.WEBP, ImageOutputFormat.JPEG, ImageOutputFormat.PNG
                )[position]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        body.addView(imagePanel, marginBottom(dp(12)))

        val mediaPanel = panel()
        mediaPanel.addView(makeText("فشرده‌سازی واقعی ویدئو و صدا", 18f, WHITE, true))
        mediaPanel.addView(makeText(
            "بازکدگذاری روی همین گوشی؛ تبدیل ویدئو به MP4 و فایل صوتی به M4A، با انتخاب کیفیت و وضوح خروجی.",
            12f, MUTED, false
        ), marginTop(dp(7)))
        mediaPickButton = button(View.generateViewId(), "انتخاب فایل صوتی یا ویدئویی", ACCENT, BG) {
            pickMediaFile()
        }
        mediaPanel.addView(mediaPickButton, marginTop(dp(12)))
        mediaSummary = makeText("هنوز فایل رسانه‌ای انتخاب نشده است.", 12f, MUTED, true)
        mediaPanel.addView(mediaSummary, marginTop(dp(9)))
        mediaPanel.addView(makeText("کیفیت خروجی", 12f, MUTED, true), marginTop(dp(10)))
        mediaQualitySpinner = Spinner(this).apply {
            adapter = adapter(listOf("کم‌حجم", "متعادل", "کیفیت بالا"))
            setSelection(1)
        }
        mediaPanel.addView(mediaQualitySpinner, marginTop(dp(3)))
        mediaQualitySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                mediaQuality = listOf(
                    MediaQuality.SMALL, MediaQuality.BALANCED, MediaQuality.HIGH
                )[position]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        mediaPanel.addView(makeText("حداکثر ارتفاع ویدئو", 12f, MUTED, true), marginTop(dp(8)))
        mediaResolutionSpinner = Spinner(this).apply {
            adapter = adapter(listOf("حفظ وضوح اصلی", "1080p", "720p", "480p", "360p"))
            setSelection(2)
        }
        mediaPanel.addView(mediaResolutionSpinner, marginTop(dp(3)))
        mediaPanel.addView(makeText("حداکثر حجم خروجی (MB، اختیاری)", 12f, MUTED, true), marginTop(dp(10)))
        mediaTargetSizeInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            textSize = 14f
            setTextColor(WHITE)
            setHintTextColor(MUTED)
            hint = "مثلاً ۲۵؛ خالی = بدون محدودیت"
            background = rounded(SECONDARY, dp(12).toFloat(), STROKE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        mediaPanel.addView(mediaTargetSizeInput, marginTop(dp(4)))
        mediaResolutionSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                mediaTargetHeight = listOf(0, 1080, 720, 480, 360)[position]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        mediaPanel.addView(makeText(
            "برای فایل صوتی فقط نرخ بیت صدا تنظیم می‌شود. هیچ فایل اصلی حذف یا بازنویسی نمی‌شود؛ خروجی جداگانه ذخیره می‌شود.",
            11f, WARNING, false
        ), marginTop(dp(8)))
        mediaCompressButton = button(View.generateViewId(), "فشرده‌سازی و ذخیره رسانه", SECONDARY, WHITE) {
            prepareMediaDestination()
        }.apply { isEnabled = false }
        mediaPanel.addView(mediaCompressButton, marginTop(dp(12)))
        body.addView(mediaPanel, marginBottom(dp(12)))

        val pdfPanel = panel()
        pdfPanel.addView(makeText("بهینه‌سازی اسناد PDF", 18f, WHITE, true))
        pdfPanel.addView(makeText(
            "بازنویسی ساختار PDF، پاک‌سازی اطلاعات شناسایی سند و نگه‌داری متن و صفحه‌ها؛ فایل اصلی دست‌نخورده می‌ماند.",
            12f, MUTED, false
        ), marginTop(dp(7)))
        pdfPickButton = button(View.generateViewId(), "انتخاب فایل‌های PDF", ACCENT, BG) { pickPdfFiles() }
        pdfPanel.addView(pdfPickButton, marginTop(dp(12)))
        pdfSummary = makeText("هنوز سندی انتخاب نشده است.", 12f, MUTED, true)
        pdfPanel.addView(pdfSummary, marginTop(dp(9)))
        pdfPanel.addView(makeText(
            "این روش متن و صفحه‌ها را به تصویر تبدیل نمی‌کند. کاهش حجم تضمین‌شده نیست؛ PDFهای اسکن‌شده یا دارای تصاویر حجیم ممکن است به فشرده‌سازی تصویری جداگانه نیاز داشته باشند. بازنویسی، امضای دیجیتال قبلی را معتبر نگه نمی‌دارد.",
            11f, WARNING, false
        ), marginTop(dp(8)))
        pdfOptimizeButton = button(View.generateViewId(), "پاک‌سازی و بهینه‌سازی PDF", SECONDARY, WHITE) {
            optimizeSelectedPdfs()
        }.apply { isEnabled = false }
        pdfPanel.addView(pdfOptimizeButton, marginTop(dp(12)))
        body.addView(pdfPanel, marginBottom(dp(12)))

        val settings = panel()
        settings.addView(makeText("تنظیمات فشرده‌سازی", 16f, WHITE, true))
        settings.addView(makeText("قالب خروجی", 12f, MUTED, true), marginTop(dp(10)))
        formatSpinner = Spinner(this).apply {
            id = R.id.format_spinner
            adapter = adapter(formats.map { it.title + "  ·  ." + it.extension })
        }
        settings.addView(formatSpinner, marginTop(dp(3)))
        settings.addView(makeText("سطح فشرده‌سازی", 12f, MUTED, true), marginTop(dp(10)))
        levelSpinner = Spinner(this).apply {
            id = R.id.level_spinner
            adapter = adapter(CompressionLevel.values().map { it.title })
            setSelection(1)
        }
        settings.addView(levelSpinner, marginTop(dp(3)))
        settings.addView(makeText(
            "سریع = زمان کمتر؛ حداکثر = مصرف بیشتر پردازنده و باتری.",
            11f, MUTED, false
        ), marginTop(dp(7)))
        settings.addView(makeText(
            "عکس، ویدئو، موسیقی و PDF معمولاً از قبل فشرده‌اند؛ کوچک‌شدن زیاد تضمین نمی‌شود.",
            11f, WARNING, false
        ), marginTop(dp(7)))
        body.addView(settings, marginBottom(dp(12)))

        formatSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                format = formats[position]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        levelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                level = CompressionLevel.values()[position]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val sourcePanel = panel()
        sourcePanel.addView(makeText("فایل‌ها و پوشه‌های ورودی", 16f, WHITE, true))
        sourcePanel.addView(makeText(
            "می‌توانی چند نوبت فایل یا پوشه اضافه کنی؛ مسیرهای تو در تو حفظ می‌شوند.",
            12f, MUTED, false
        ), marginTop(dp(6)))
        val pickRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        addFiles = button(R.id.action_add_files, "افزودن فایل‌ها", ACCENT, BG) { pickFiles() }
        addFolder = button(R.id.action_add_folder, "افزودن پوشه", SECONDARY, WHITE) { pickFolder() }
        pickRow.addView(addFiles, LinearParams(0, dp(52), 1f).apply { marginEnd = dp(5) })
        pickRow.addView(addFolder, LinearParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        sourcePanel.addView(pickRow, marginTop(dp(12)))
        summary = makeText("هنوز ورودی‌ای انتخاب نشده است.", 12f, MUTED, true).apply {
            id = R.id.source_summary
        }
        sourcePanel.addView(summary, marginTop(dp(12)))
        fileList = makeText("", 11f, MUTED, false).apply { setLineSpacing(dp(3).toFloat(), 1f) }
        sourcePanel.addView(fileList, marginTop(dp(7)))
        clearButton = button(R.id.action_clear, "پاک‌کردن فهرست", SECONDARY, WHITE) { clearSources() }
        sourcePanel.addView(clearButton, marginTop(dp(10)))
        body.addView(sourcePanel, marginBottom(dp(12)))

        val actions = panel()
        actions.addView(makeText("شروع عملیات", 16f, WHITE, true))
        createButton = button(R.id.action_compress, "ساخت آرشیو", ACCENT, BG) { createArchive() }
        actions.addView(createButton, marginTop(dp(12)))
        extractButton = button(R.id.action_extract, "استخراج فایل فشرده", SECONDARY, WHITE) { pickArchive() }
        actions.addView(extractButton, marginTop(dp(8)))
        cancelButton = button(R.id.action_cancel, "لغو عملیات", Color.rgb(82, 43, 52), WHITE) {
            cancelActiveOperation()
        }.apply { visibility = View.GONE }
        actions.addView(cancelButton, marginTop(dp(8)))
        body.addView(actions, marginBottom(dp(12)))

        val statusPanel = panel()
        statusPanel.addView(makeText("وضعیت و پیشرفت", 14f, WHITE, true))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            id = R.id.progress_bar
            max = 100
            progressTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(STROKE)
            visibility = View.GONE
        }
        statusPanel.addView(progress, marginTop(dp(10)))
        progressText = makeText("", 11f, ACCENT, true)
        statusPanel.addView(progressText, marginTop(dp(5)))
        status = makeText("آماده", 12f, MUTED, false).apply { id = R.id.status_text }
        statusPanel.addView(status, marginTop(dp(7)))
        body.addView(statusPanel, marginBottom(dp(12)))

        body.addView(makeText(
            "پردازش روی همین دستگاه انجام می‌شود. دسترسی فقط به فایل‌ها و پوشه‌هایی داده می‌شود که خودت انتخاب می‌کنی.",
            11f, MUTED, false
        ).apply { gravity = Gravity.CENTER }, marginBottom(dp(8)))

        scroll.addView(body)
        page.addView(scroll, LinearParams(-1, -1))
        setContentView(page)
    }

    private fun adapter(items: List<String>) =
        ArrayAdapter(this, android.R.layout.simple_spinner_item, items).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    private fun pickMediaFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "audio/*"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        launchPicker(intent, REQ_MEDIA_FILE)
    }

    private fun addMediaFile(data: Intent) {
        keepReadPermissions(data)
        val uri = selectedUris(data).firstOrNull()
        if (uri == null) {
            showStatus("فایل رسانه‌ای انتخاب نشد.", true)
            return
        }

        val token = ++mediaOperationToken
        mediaUri = uri
        mediaInfo = null
        mediaSummary.text = "در حال بررسی مشخصات فایل..."
        mediaCompressButton.isEnabled = false
        setBusy(true, "در حال بررسی رسانه...")
        activeTask = worker.submit {
            try {
                val inspected = MediaOptimizer.inspect(this, uri)
                val sourceBytes = displaySize(uri) ?: inspected.sourceBytes
                val info = inspected.copy(sourceBytes = sourceBytes)
                val name = displayName(uri)
                postToActiveActivity {
                    if (token != mediaOperationToken) return@postToActiveActivity
                    activeTask = null
                    mediaInfo = info
                    mediaSummary.text = buildMediaSummary(name, info)
                    mediaCompressButton.isEnabled = true
                    mediaResolutionSpinner.isEnabled = info.hasVideo
                    setBusy(false, "رسانه آماده فشرده‌سازی است.")
                }
            } catch (error: Exception) {
                postToActiveActivity {
                    if (token != mediaOperationToken) return@postToActiveActivity
                    activeTask = null
                    mediaInfo = null
                    mediaSummary.text = "بررسی این فایل ممکن نشد."
                    setBusy(false, error.localizedMessage ?: "فایل صوتی یا ویدئویی معتبر نیست.", true)
                }
            }
        }
    }

    private fun buildMediaSummary(name: String, info: MediaInfo): String {
        val type = when {
            info.hasVideo && info.hasAudio -> "ویدئو همراه صدا"
            info.hasVideo -> "ویدئو بدون صدا"
            else -> "فایل صوتی"
        }
        val dimensions = if (info.hasVideo && info.videoWidth > 0 && info.videoHeight > 0) {
            " · ${info.videoWidth}×${info.videoHeight}"
        } else ""
        val duration = if (info.durationMs > 0L) " · ${humanDuration(info.durationMs)}" else ""
        val size = if (info.sourceBytes > 0L) " · ${humanSize(info.sourceBytes)}" else ""
        return "$name\n$type$dimensions$duration$size"
    }

    private fun prepareMediaDestination() {
        val uri = mediaUri
        val info = mediaInfo
        if (uri == null || info == null) {
            showStatus("ابتدا یک فایل صوتی یا ویدئویی انتخاب کن.", true)
            return
        }
        val originalName = displayName(uri)
        val extension = if (info.hasVideo) "mp4" else "m4a"
        val outputMime = if (info.hasVideo) "video/mp4" else "audio/mp4"
        val stem = ArchivePathPolicy.safeFileName(
            originalName.substringBeforeLast('.', originalName).ifBlank { "media" }
        )
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = outputMime
            putExtra(Intent.EXTRA_TITLE, "$stem-compressed.$extension")
        }
        launchPicker(intent, REQ_MEDIA_OUTPUT)
    }

    private fun compressMediaTo(destination: Uri) {
        val source = mediaUri ?: return showStatus("فایل ورودی در دسترس نیست.", true)
        val info = mediaInfo ?: return showStatus("مشخصات فایل ورودی در دسترس نیست.", true)
        val targetText = mediaTargetSizeInput.text.toString().trim()
        val normalizedTargetText = targetText.map { digit ->
            when (digit) {
                in '۰'..'۹' -> ('0'.code + digit.code - '۰'.code).toChar()
                in '٠'..'٩' -> ('0'.code + digit.code - '٠'.code).toChar()
                else -> digit
            }
        }.joinToString("")
        val targetMegabytes = if (normalizedTargetText.isBlank()) {
            null
        } else {
            normalizedTargetText.toLongOrNull()?.takeIf { it in 1L..4096L }
                ?: return showStatus("حجم هدف باید عددی بین ۱ تا ۴۰۹۶ مگابایت باشد.", true)
        }
        val targetBytes = targetMegabytes?.times(1024L * 1024L)
        val options = MediaCompressionOptions(
            quality = mediaQuality,
            targetVideoHeight = if (info.hasVideo) mediaTargetHeight else 0,
            targetSizeBytes = targetBytes
        )
        val plan = try {
            MediaCompressionPlanner.create(info, options)
        } catch (error: Exception) {
            showStatus(error.localizedMessage ?: "تنظیمات فشرده‌سازی معتبر نیست.", true)
            return
        }

        val extension = if (info.hasVideo) ".mp4" else ".m4a"
        val temporary = try {
            File.createTempFile("arzip-media-", extension, cacheDir)
        } catch (error: Exception) {
            deleteCreatedDocument(destination)
            showStatus("ساخت فضای موقت برای پردازش ممکن نشد.", true)
            return
        }

        val token = ++mediaOperationToken
        mediaTempFile = temporary
        mediaOutputUri = destination
        setBusy(true, "در حال آماده‌سازی موتور رسانه...")
        progress.isIndeterminate = true
        progressText.text = "در حال شروع پردازش..."

        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: androidx.media3.transformer.Composition, result: ExportResult) {
                if (token != mediaOperationToken || uiDestroyed) {
                    temporary.delete()
                    return
                }
                stopMediaProgress()
                activeTransformer = null
                progress.isIndeterminate = true
                progressText.text = "در حال ذخیره فایل خروجی..."
                copyMediaOutput(temporary, destination, info, token, plan)
            }

            override fun onError(
                composition: androidx.media3.transformer.Composition,
                result: ExportResult,
                exception: ExportException
            ) {
                if (token != mediaOperationToken) return
                stopMediaProgress()
                activeTransformer = null
                temporary.delete()
                mediaTempFile = null
                mediaOutputUri = null
                deleteCreatedDocument(destination)
                setBusy(false, "فشرده‌سازی رسانه انجام نشد: " +
                    (exception.localizedMessage ?: "کدک یا قالب این فایل پشتیبانی نشد."), true)
            }
        }

        try {
            val transformer = MediaOptimizer.createTransformer(this, info, plan, listener)
            activeTransformer = transformer
            val editedItem = MediaOptimizer.createEditedMediaItem(source, info, plan)
            transformer.start(editedItem, temporary.absolutePath)
            startMediaProgress(transformer, token)
            val estimated = if (plan.videoBitrateEstimated) {
                "؛ نرخ بیت ویدئو تخمینی است"
            } else ""
            val targetNotice = when {
                plan.targetSizeBytes == null -> ""
                plan.targetTotalBitrateBps == null -> "؛ مدت فایل برای برآورد حجم هدف در دسترس نیست"
                plan.targetSizeFeasible == false -> "؛ حجم هدف از حداقل نرخ بیت امن کمتر است"
                else -> "؛ نرخ بیت بر اساس حجم هدف تخمین زده شد"
            }
            showStatus("پردازش رسانه آغاز شد$estimated$targetNotice.", false)
        } catch (error: Exception) {
            activeTransformer = null
            stopMediaProgress()
            temporary.delete()
            mediaTempFile = null
            mediaOutputUri = null
            deleteCreatedDocument(destination)
            setBusy(false, error.localizedMessage ?: "شروع موتور فشرده‌سازی ممکن نشد.", true)
        }
    }

    private fun startMediaProgress(transformer: Transformer, token: Long) {
        stopMediaProgress()
        val holder = ProgressHolder()
        val runnable = object : Runnable {
            override fun run() {
                if (token != mediaOperationToken || activeTransformer !== transformer || uiDestroyed) return
                try {
                    val state = transformer.getProgress(holder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        progress.isIndeterminate = false
                        progress.progress = holder.progress.coerceIn(0, 100)
                        progressText.text = holder.progress.coerceIn(0, 100).toString() + "٪"
                    } else if (state == Transformer.PROGRESS_STATE_UNAVAILABLE) {
                        progress.isIndeterminate = true
                        progressText.text = "در حال پردازش رسانه..."
                    }
                } catch (_: IllegalStateException) {
                    progress.isIndeterminate = true
                }
                main.postDelayed(this, 500L)
            }
        }
        mediaProgressRunnable = runnable
        main.post(runnable)
    }

    private fun stopMediaProgress() {
        mediaProgressRunnable?.let(main::removeCallbacks)
        mediaProgressRunnable = null
    }

    private fun copyMediaOutput(
        temporary: File,
        destination: Uri,
        info: MediaInfo,
        token: Long,
        plan: MediaCompressionPlan
    ) {
        setBusy(true, "در حال ذخیره خروجی رسانه...")
        activeTask = worker.submit {
            var copiedBytes = 0L
            try {
                FileInputStream(temporary).use { input ->
                    val output = contentResolver.openOutputStream(destination, "w")
                        ?: throw IOException("باز کردن فایل مقصد ممکن نشد.")
                    output.use { target ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) {
                                throw InterruptedIOException("ذخیره خروجی لغو شد.")
                            }
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            target.write(buffer, 0, count)
                            copiedBytes += count.toLong()
                        }
                        target.flush()
                    }
                }
                temporary.delete()
                postToActiveActivity {
                    if (token != mediaOperationToken) return@postToActiveActivity
                    activeTask = null
                    mediaTempFile = null
                    mediaOutputUri = null
                    setBusy(false, "فایل رسانه با موفقیت ذخیره شد.")
                    val original = info.sourceBytes
                    val report = when {
                        original <= 0L -> "خروجی: ${humanSize(copiedBytes)}"
                        copiedBytes < original -> {
                            val saved = original - copiedBytes
                            val percent = saved.toDouble() * 100.0 / original.toDouble()
                            "کاهش حجم: ${humanSize(saved)} ( ${percent.toInt()}٪ )"
                        }
                        copiedBytes > original -> "خروجی ${humanSize(copiedBytes - original)} بزرگ‌تر شد؛ کیفیت یا وضوح کمتر را انتخاب کن."
                        else -> "حجم خروجی تقریباً برابر ورودی است."
                    }
                    val targetReport = plan.targetSizeBytes?.let { target ->
                        when {
                            copiedBytes <= target -> "؛ حجم هدف رعایت شد"
                            plan.targetTotalBitrateBps == null -> "؛ مدت فایل برای برآورد حجم هدف در دسترس نبود"
                            plan.targetSizeFeasible == false -> "؛ حجم هدف از حداقل نرخ بیت امن کمتر بود"
                            else -> "؛ خروجی از حجم هدف تقریبی ${humanSize(target)} بیشتر شد"
                        }
                    } ?: ""
                    mediaSummary.text = buildMediaSummary(
                        displayName(destination),
                        info.copy(sourceBytes = copiedBytes)
                    ) + "\n" + report + targetReport
                    showStatus("پردازش کامل شد؛ فایل اصلی دست‌نخورده باقی ماند.", false)
                }
            } catch (error: Exception) {
                temporary.delete()
                deleteCreatedDocument(destination)
                postToActiveActivity {
                    if (token != mediaOperationToken) return@postToActiveActivity
                    activeTask = null
                    mediaTempFile = null
                    mediaOutputUri = null
                    setBusy(false, error.localizedMessage ?: "ذخیره خروجی رسانه ناموفق بود.", true)
                }
            }
        }
    }

    private fun cancelActiveOperation() {
        mediaOperationToken++
        stopMediaProgress()
        try {
            activeTransformer?.cancel()
        } catch (_: Exception) {
            // The Transformer may already have completed or been released.
        }
        activeTransformer = null
        mediaTempFile?.delete()
        mediaTempFile = null
        mediaOutputUri?.let(::deleteCreatedDocument)
        mediaOutputUri = null
        activeTask?.cancel(true)
        activeTask = null
        setBusy(false, "عملیات لغو شد؛ فایل اصلی تغییر نکرد.")
    }

    private fun deleteCreatedDocument(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } catch (_: Exception) {
            try { DocumentFile.fromSingleUri(this, uri)?.delete() } catch (_: Exception) { }
        }
    }

    private fun humanDuration(durationMs: Long): String {
        val totalSeconds = durationMs.coerceAtLeast(0L) / 1_000L
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun pickPdfFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        launchPicker(intent, REQ_PDF_FILES)
    }

    private fun pickPdfDestination() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        launchPicker(intent, REQ_PDF_DESTINATION)
    }

    private fun addPdfFiles(data: Intent) {
        keepReadPermissions(data)
        var added = 0
        selectedUris(data).forEach { uri ->
            val name = displayName(uri)
            val mime = contentResolver.getType(uri).orEmpty()
            if (mime != "application/pdf" && !name.endsWith(".pdf", true)) return@forEach
            if (pdfUris.size < MAX_PDF_BATCH && uri !in pdfUris) {
                pdfUris += uri
                added++
            }
        }
        pdfSummary.text = pdfUris.size.toString() + " سند PDF انتخاب شده است."
        pdfOptimizeButton.isEnabled = pdfUris.isNotEmpty() && !busy
        showStatus(
            if (added > 0) "$added سند PDF اضافه شد."
            else "سند جدیدی اضافه نشد؛ سقف $MAX_PDF_BATCH فایل یا انتخاب تکراری.",
            added == 0
        )
    }

    private fun optimizeSelectedPdfs() {
        if (pdfUris.isEmpty()) {
            showStatus("ابتدا یک یا چند سند PDF انتخاب کن.", true)
            return
        }
        pendingPdfUris = pdfUris.toList()
        pickPdfDestination()
    }

    private fun pickImageFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        launchPicker(intent, REQ_IMAGE_FILES)
    }

    private fun pickImageDestination() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        launchPicker(intent, REQ_IMAGE_DESTINATION)
    }

    private fun optimizeSelectedImages() {
        if (imageUris.isEmpty()) {
            showStatus("ابتدا یک یا چند تصویر انتخاب کن.", true)
            return
        }
        pendingImageUris = imageUris.toList()
        pickImageDestination()
    }

    private fun addImageFiles(data: Intent) {
        keepReadPermissions(data)
        val selected = selectedUris(data)
        var added = 0
        selected.forEach { uri ->
            val mime = contentResolver.getType(uri).orEmpty()
            if (!mime.startsWith("image/")) return@forEach
            if (imageUris.size >= 200) return@forEach
            if (imageUris.none { it == uri }) {
                imageUris += uri
                added++
            }
        }
        imageSummary.text = imageUris.size.toString() + " تصویر انتخاب شده است."
        imageOptimizeButton.isEnabled = imageUris.isNotEmpty() && !busy
        showStatus(
            if (added > 0) "$added تصویر اضافه شد." else "تصویر جدیدی اضافه نشد؛ سقف ۲۰۰ فایل یا انتخاب تکراری.",
            added == 0
        )
    }

    private fun pickFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        launchPicker(intent, REQ_FILES)
    }

    private fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        launchPicker(intent, REQ_FOLDER)
    }

    private fun createArchive() {
        if (sources.isEmpty()) {
            showStatus("ابتدا فایل یا پوشه اضافه کن.", true)
            return
        }
        if (format in setOf(ArchiveFormat.GZIP, ArchiveFormat.BZIP2, ArchiveFormat.XZ) &&
            (sources.size != 1 || sources.single().isDirectory)
        ) {
            showStatus("قالب " + format.title + " فقط یک فایل را می‌پذیرد؛ برای چند ورودی ZIP یا TAR انتخاب کن.", true)
            return
        }
        pendingFormat = format
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = pendingFormat.mimeType
            putExtra(Intent.EXTRA_TITLE, "ArZip_" + stamp() + "." + pendingFormat.extension)
        }
        launchPicker(intent, REQ_CREATE)
    }

    private fun pickArchive() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        launchPicker(intent, REQ_ARCHIVE)
    }

    private fun pickDestination() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        launchPicker(intent, REQ_DESTINATION)
    }

    private fun launchPicker(intent: Intent, code: Int) {
        try {
            startActivityForResult(intent, code)
        } catch (_: ActivityNotFoundException) {
            showStatus("انتخاب‌گر فایل در گوشی پیدا نشد.", true)
        } catch (error: Exception) {
            showStatus("باز کردن انتخاب‌گر ممکن نشد: " + (error.localizedMessage ?: "خطای نامشخص"), true)
        }
    }

    @Deprecated("Uses Android Storage Access Framework for broad compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) {
            if (requestCode == REQ_IMAGE_DESTINATION) pendingImageUris = emptyList()
            if (requestCode == REQ_PDF_DESTINATION) pendingPdfUris = emptyList()
            showStatus("انتخاب لغو شد؛ فهرست فعلی حفظ شد.", false)
            return
        }
        when (requestCode) {
            REQ_MEDIA_FILE -> addMediaFile(data)
            REQ_MEDIA_OUTPUT -> {
                val destination = data.data
                if (destination == null) {
                    showStatus("محل ذخیره فایل رسانه‌ای مشخص نشد.", true)
                } else {
                    keepFolderPermission(destination, data.flags)
                    compressMediaTo(destination)
                }
            }
            REQ_IMAGE_FILES -> addImageFiles(data)
            REQ_PDF_FILES -> addPdfFiles(data)
            REQ_PDF_DESTINATION -> {
                val folder = data.data
                val documents = pendingPdfUris
                pendingPdfUris = emptyList()
                if (folder == null || documents.isEmpty()) {
                    showStatus("پوشه مقصد یا اسناد انتخاب‌شده در دسترس نیستند.", true)
                } else {
                    keepFolderPermission(folder, data.flags)
                    optimizePdfsTo(documents, folder)
                }
            }
            REQ_IMAGE_DESTINATION -> {
                val folder = data.data
                val images = pendingImageUris
                pendingImageUris = emptyList()
                if (folder == null || images.isEmpty()) {
                    showStatus("پوشه مقصد یا تصاویر انتخاب‌شده در دسترس نیستند.", true)
                } else {
                    keepFolderPermission(folder, data.flags)
                    optimizeImagesTo(images, folder)
                }
            }
            REQ_FILES -> addFiles(data)
            REQ_FOLDER -> addFolder(data)
            REQ_CREATE -> {
                val uri = data.data
                if (uri == null) showStatus("محل ذخیره آرشیو مشخص نشد.", true)
                else compressTo(uri, sources.toList(), pendingFormat, level)
            }
            REQ_ARCHIVE -> {
                val uri = data.data
                if (uri == null) {
                    showStatus("فایل آرشیو انتخاب نشد.", true)
                } else {
                    val name = displayName(uri)
                    val found = detectFormat(name, contentResolver.getType(uri).orEmpty())
                    if (found == null) showStatus("قالب فایل پشتیبانی نمی‌شود.", true)
                    else {
                        pendingArchive = uri
                        pickDestination()
                    }
                }
            }
            REQ_DESTINATION -> {
                val folder = data.data
                val archive = pendingArchive
                pendingArchive = null
                if (folder == null || archive == null) {
                    showStatus("فایل یا پوشه مقصد مشخص نشد.", true)
                } else {
                    keepFolderPermission(folder, data.flags)
                    extractArchive(archive, folder)
                }
            }
        }
    }

    private fun addFiles(data: Intent) {
        val uris = selectedUris(data)
        if (uris.isEmpty()) {
            showStatus("فایلی انتخاب نشد.", true)
            return
        }
        keepReadPermissions(data)
        var added = 0
        uris.forEach { uri ->
            if (sources.size >= ArchiveEngine.DEFAULT_MAX_ENTRIES) return@forEach
            if (!sourceKeys.add(uri.toString())) return@forEach
            val name = ArchivePathPolicy.safeFileName(displayName(uri))
            sources += ArchiveSource(name, displaySize(uri), false) {
                contentResolver.openInputStream(uri) ?: throw IOException("خواندن فایل " + name + " ممکن نیست.")
            }
            added++
        }
        refreshSources()
        showStatus(if (added > 0) added.toString() + " فایل اضافه شد." else "فایل‌ها قبلاً انتخاب شده‌اند.", false)
    }

    private fun addFolder(data: Intent) {
        val uri = data.data ?: return showStatus("پوشه انتخاب‌شده قابل دسترسی نیست.", true)
        keepFolderPermission(uri, data.flags)
        val root = DocumentFile.fromTreeUri(this, uri)
            ?: return showStatus("بازکردن پوشه ممکن نشد.", true)
        val before = sources.size
        try {
            collectFolder(root, ArchivePathPolicy.safeFileName(root.name ?: "Folder"), 0)
            refreshSources()
            showStatus((sources.size - before).toString() + " مورد از پوشه اضافه شد.", false)
        } catch (error: Exception) {
            refreshSources()
            showStatus("خواندن پوشه کامل نشد: " + (error.localizedMessage ?: "خطای دسترسی"), true)
        }
    }

    private fun collectFolder(folder: DocumentFile, path: String, depth: Int) {
        if (depth > 48) throw IOException("عمق پوشه‌ها بیش از حد مجاز است.")
        if (sources.size >= ArchiveEngine.DEFAULT_MAX_ENTRIES) throw IOException("تعداد ورودی‌ها به سقف مجاز رسید.")
        if (sourceKeys.add("dir:" + folder.uri)) {
            sources += ArchiveSource(path, 0L, true) { throw IOException("پوشه جریان فایل ندارد.") }
        }
        folder.listFiles().forEach { child ->
            if (sources.size >= ArchiveEngine.DEFAULT_MAX_ENTRIES) throw IOException("تعداد ورودی‌ها به سقف مجاز رسید.")
            val childName = ArchivePathPolicy.safeFileName(child.name ?: "file")
            val childPath = path + "/" + childName
            if (child.isDirectory) {
                collectFolder(child, childPath, depth + 1)
            } else if (child.isFile && sourceKeys.add(child.uri.toString())) {
                sources += ArchiveSource(childPath, displaySize(child.uri), false) {
                    contentResolver.openInputStream(child.uri)
                        ?: throw IOException("خواندن فایل " + childPath + " ممکن نیست.")
                }
            }
        }
    }

    private fun selectedUris(data: Intent): List<Uri> =
        SharedUriExtractor.extract(data)

    private fun optimizeImagesTo(images: List<Uri>, destination: Uri) {
        val targetText = imageTargetSizeInput.text.toString().trim()
        val normalizedTargetText = targetText.map { digit ->
            when (digit) {
                in '۰'..'۹' -> ('0'.code + digit.code - '۰'.code).toChar()
                in '٠'..'٩' -> ('0'.code + digit.code - '٠'.code).toChar()
                else -> digit
            }
        }.joinToString("")
        val targetKilobytes = if (normalizedTargetText.isBlank()) {
            null
        } else {
            normalizedTargetText.toLongOrNull()?.takeIf { it in 5L..20_480L }
                ?: return showStatus("حجم هدف باید عددی بین ۵ تا ۲۰٬۴۸۰ کیلوبایت باشد.", true)
        }
        val targetBytes = targetKilobytes?.times(1024L)
        val options = ImageOptions(
            maxDimension = imageMaxDimension,
            quality = imageQuality,
            format = imageOutputFormat,
            targetSizeBytes = targetBytes
        )
        runTask("در حال بهینه‌سازی تصاویر...") { callback ->
            val root = DocumentFile.fromTreeUri(this, destination)
                ?: throw IOException("پوشه مقصد قابل دسترسی نیست.")
            var completed = 0
            var failed = 0
            var inputBytes = 0L
            var outputBytes = 0L
            var targetMisses = 0
            val failureNames = mutableListOf<String>()
            images.forEachIndexed { index, uri ->
                if (Thread.currentThread().isInterrupted) {
                    throw java.io.InterruptedIOException("عملیات توسط کاربر لغو شد.")
                }
                val originalName = displayName(uri)
                var outputFile: DocumentFile? = null
                try {
                    val stem = ArchivePathPolicy.safeFileName(
                        originalName.substringBeforeLast('.', originalName).ifBlank { "image" }
                    )
                    val proposed = stem + "-optimized." + options.format.extension
                    val uniqueName = ArchivePathPolicy.uniqueFileName(proposed) {
                        root.findFile(it) != null
                    }
                    outputFile = root.createFile(options.format.mimeType, uniqueName)
                        ?: throw IOException("ساخت فایل خروجی ممکن نشد.")
                    val result = contentResolver.openOutputStream(outputFile.uri, "w")?.use { output ->
                        ImageOptimizer.optimize(
                            openInput = {
                                contentResolver.openInputStream(uri)
                                    ?: throw IOException("خواندن تصویر $originalName ممکن نیست.")
                            },
                            output = output,
                            options = options
                        )
                    } ?: throw IOException("بازکردن فایل مقصد ممکن نشد.")
                    completed++
                    displaySize(uri)?.takeIf { it > 0L }?.let { inputBytes += it }
                    outputBytes += result.outputBytes
                    if (targetBytes != null && result.targetSizeAchieved != true) targetMisses++
                } catch (error: Exception) {
                    if (error is java.io.InterruptedIOException || Thread.currentThread().isInterrupted) throw error
                    outputFile?.delete()
                    failed++
                    if (failureNames.size < 4) failureNames += originalName
                }
                callback(ArchiveProgress(index + 1, images.size, originalName, outputBytes))
            }
            val sizeReport = if (inputBytes > 0L) {
                val delta = inputBytes - outputBytes
                when {
                    delta > 0L -> "؛ کاهش حجم مجموع: " + humanSize(delta) +
                        " (" + (delta.toDouble() * 100.0 / inputBytes).toInt() + "٪)"
                    delta < 0L -> "؛ خروجی " + humanSize(-delta) + " بزرگ‌تر شد"
                    else -> "؛ حجم مجموع تقریباً ثابت ماند"
                }
            } else {
                "؛ اندازه فایل‌های ورودی از ارائه‌دهنده قابل‌خواندن نبود"
            }
            val targetReport = targetBytes?.let {
                if (targetMisses == 0) {
                    "؛ سقف حجم " + humanSize(it) + " برای تصاویر پردازش‌شده رعایت شد"
                } else {
                    "؛ سقف حجم " + humanSize(it) + " برای $targetMisses تصویر حاصل نشد"
                }
            } ?: ""
            val failures = if (failed > 0) {
                "؛ ناموفق: $failed" + if (failureNames.isNotEmpty()) " (" + failureNames.joinToString("، ") + ")" else ""
            } else ""
            "تصاویر آماده شدند: $completed از ${images.size}" + sizeReport + targetReport + failures +
                "؛ فایل‌های اصلی تغییر نکردند."
        }
    }

    private fun optimizePdfsTo(documents: List<Uri>, destination: Uri) {
        runTask("در حال پاک‌سازی اسناد PDF...") { callback ->
            val root = DocumentFile.fromTreeUri(this, destination)
                ?: throw IOException("پوشه مقصد قابل دسترسی نیست.")
            var completed = 0
            var failed = 0
            var inputBytes = 0L
            var outputBytes = 0L
            val failureNames = mutableListOf<String>()
            documents.forEachIndexed { index, uri ->
                if (Thread.currentThread().isInterrupted) {
                    throw java.io.InterruptedIOException("عملیات توسط کاربر لغو شد.")
                }
                val originalName = displayName(uri)
                var outputFile: DocumentFile? = null
                try {
                    val stem = ArchivePathPolicy.safeFileName(
                        originalName.substringBeforeLast('.', originalName).ifBlank { "document" }
                    )
                    val uniqueName = ArchivePathPolicy.uniqueFileName(stem + "-optimized.pdf") {
                        root.findFile(it) != null
                    }
                    outputFile = root.createFile("application/pdf", uniqueName)
                        ?: throw IOException("ساخت فایل خروجی ممکن نشد.")
                    val result = contentResolver.openOutputStream(outputFile.uri, "w")?.use { output ->
                        PdfOptimizer.optimize(
                            context = this,
                            openInput = {
                                contentResolver.openInputStream(uri)
                                    ?: throw IOException("خواندن سند $originalName ممکن نیست.")
                            },
                            output = output,
                            tempDirectory = cacheDir
                        )
                    } ?: throw IOException("بازکردن فایل مقصد ممکن نشد.")
                    completed++
                    displaySize(uri)?.takeIf { it > 0L }?.let { inputBytes += it }
                    outputBytes += result.outputBytes
                } catch (error: Exception) {
                    if (error is java.io.InterruptedIOException || Thread.currentThread().isInterrupted) throw error
                    outputFile?.delete()
                    failed++
                    if (failureNames.size < 4) failureNames += originalName
                }
                callback(ArchiveProgress(index + 1, documents.size, originalName, outputBytes))
            }
            val delta = inputBytes - outputBytes
            val report = when {
                inputBytes <= 0L -> "؛ اندازه ورودی از ارائه‌دهنده قابل‌خواندن نبود"
                delta > 0L -> "؛ کاهش حجم گزارش‌شده: " + humanSize(delta) +
                    " (" + (delta.toDouble() * 100.0 / inputBytes).toInt() + "٪)"
                delta < 0L -> "؛ خروجی " + humanSize(-delta) + " بزرگ‌تر شد"
                else -> "؛ حجم تقریباً ثابت ماند"
            }
            val failures = if (failed > 0) "؛ ناموفق: $failed" +
                if (failureNames.isNotEmpty()) " (" + failureNames.joinToString("، ") + ")" else "" else ""
            "اسناد PDF پردازش شدند: $completed از ${documents.size}" + report + failures +
                "؛ متن و صفحه‌ها حفظ شدند و فایل‌های اصلی تغییر نکردند."
        }
    }

    private fun compressTo(uri: Uri, input: List<ArchiveSource>, outputFormat: ArchiveFormat, preset: CompressionLevel) {
        runTask("در حال ساخت " + outputFormat.title + "...") { callback ->
            val output = contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("ساخت فایل مقصد ممکن نیست.")
            try {
                output.use {
                    ArchiveEngine.createArchive(input, it, outputFormat, preset, cacheDir, callback)
                }
            } catch (error: Exception) {
                try { DocumentsContract.deleteDocument(contentResolver, uri) } catch (_: Exception) { }
                throw error
            }
            "آرشیو " + outputFormat.title + " با موفقیت ساخته شد."
        }
    }

    private fun extractArchive(uri: Uri, destination: Uri) {
        runTask("در حال استخراج...") { callback ->
            val input = contentResolver.openInputStream(uri)
                ?: throw IOException("خواندن آرشیو ممکن نیست.")
            val result = ArchiveEngine.extractArchive(
                input, displayName(uri), SafSink(this, destination), cacheDir,
                onProgress = callback
            )
            "استخراج تمام شد: " + result.filesWritten + " فایل، " +
                result.directoriesCreated + " پوشه؛ " + result.skippedEntries + " مورد رد شد."
        }
    }

    private fun postToActiveActivity(action: () -> Unit) {
        main.post {
            if (!uiDestroyed && !isFinishing && !isDestroyed) action()
        }
    }

    private fun runTask(message: String, operation: ((ArchiveProgress) -> Unit) -> String) {
        if (busy) return
        setBusy(true, message)
        activeTask = worker.submit {
            try {
                val result = operation { updateProgress(it) }
                postToActiveActivity {
                    activeTask = null
                    setBusy(false, result, false)
                    progress.progress = 100
                    progressText.text = "تمام شد"
                }
            } catch (error: Exception) {
                val cancelled = error is java.io.InterruptedIOException || Thread.currentThread().isInterrupted
                val messageText = when {
                    cancelled -> "عملیات لغو شد."
                    error is SecurityException -> "دسترسی به فایل یا پوشه داده نشد."
                    error is java.util.zip.ZipException -> "فایل ZIP خراب یا ناقص است."
                    else -> error.localizedMessage ?: "خطای نامشخص."
                }
                postToActiveActivity {
                    activeTask = null
                    setBusy(false, messageText, !cancelled)
                }
            }
        }
    }

    private fun updateProgress(item: ArchiveProgress) {
        postToActiveActivity {
            progress.visibility = View.VISIBLE
            if (item.totalEntries > 0) {
                progress.isIndeterminate = false
                progress.progress = (item.completedEntries * 100 / item.totalEntries).coerceIn(0, 100)
                progressText.text = item.completedEntries.toString() + " از " + item.totalEntries +
                    " مورد · " + humanSize(item.bytesProcessed)
            } else {
                progress.isIndeterminate = true
                progressText.text = humanSize(item.bytesProcessed) + " پردازش شد"
            }
            showStatus("در حال پردازش: " + item.currentName, false)
        }
    }

    private fun setBusy(value: Boolean, message: String, error: Boolean = false) {
        busy = value
        addFiles.isEnabled = !value
        addFolder.isEnabled = !value
        createButton.isEnabled = !value && sources.isNotEmpty()
        extractButton.isEnabled = !value
        clearButton.isEnabled = !value && sources.isNotEmpty()
        formatSpinner.isEnabled = !value
        levelSpinner.isEnabled = !value
        imagePickButton.isEnabled = !value
        imageOptimizeButton.isEnabled = !value && imageUris.isNotEmpty()
        mediaPickButton.isEnabled = !value
        mediaCompressButton.isEnabled = !value && mediaInfo != null
        mediaQualitySpinner.isEnabled = !value
        mediaResolutionSpinner.isEnabled = !value && mediaInfo?.hasVideo == true
        mediaTargetSizeInput.isEnabled = !value
        imageQualitySpinner.isEnabled = !value
        imageTargetSizeInput.isEnabled = !value
        imageSizeSpinner.isEnabled = !value
        imageFormatSpinner.isEnabled = !value
        pdfPickButton.isEnabled = !value
        pdfOptimizeButton.isEnabled = !value && pdfUris.isNotEmpty()
        cancelButton.visibility = if (value) View.VISIBLE else View.GONE
        progress.visibility = if (value) View.VISIBLE else View.GONE
        if (!value) {
            progress.isIndeterminate = false
            progress.progress = 0
            progressText.text = ""
        }
        showStatus(message, error)
    }

    private fun refreshSources() {
        if (!::summary.isInitialized) return
        val files = sources.count { !it.isDirectory }
        val folders = sources.count { it.isDirectory }
        val sizes = sources.filterNot { it.isDirectory }.mapNotNull { it.size }
        val total = if (sizes.size == files) humanSize(sizes.sum()) else "اندازه نامشخص"
        summary.text = files.toString() + " فایل · " + folders + " پوشه · " + total
        fileList.text = sources.take(8).joinToString("\n") {
            (if (it.isDirectory) "📁 " else "• ") + it.displayName
        } + if (sources.size > 8) "\nو " + (sources.size - 8) + " مورد دیگر..." else ""
        clearButton.isEnabled = sources.isNotEmpty() && !busy
        createButton.isEnabled = sources.isNotEmpty() && !busy
    }

    private fun clearSources() {
        if (busy) return
        sources.clear()
        sourceKeys.clear()
        refreshSources()
        showStatus("فهرست انتخاب‌ها پاک شد.", false)
    }

    private fun displayName(uri: Uri): String {
        var cursor: Cursor? = null
        return try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            val index = cursor?.getColumnIndex(OpenableColumns.DISPLAY_NAME) ?: -1
            if (cursor != null && cursor.moveToFirst() && index >= 0) {
                cursor.getString(index)?.takeIf { it.isNotBlank() } ?: "file"
            } else {
                uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "file"
            }
        } catch (_: Exception) {
            "file"
        } finally {
            cursor?.close()
        }
    }

    private fun displaySize(uri: Uri): Long? {
        var cursor: Cursor? = null
        return try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            val index = cursor?.getColumnIndex(OpenableColumns.SIZE) ?: -1
            if (cursor != null && cursor.moveToFirst() && index >= 0 && !cursor.isNull(index)) {
                cursor.getLong(index).takeIf { it >= 0L }
            } else {
                DocumentFile.fromSingleUri(this, uri)?.length()?.takeIf { it > 0L }
            }
        } catch (_: Exception) {
            null
        } finally {
            cursor?.close()
        }
    }

    private fun detectFormat(name: String, mime: String): ArchiveFormat? =
        ArchiveFormat.fromFileName(name) ?: when (mime.lowercase(Locale.ROOT)) {
            "application/zip", "application/x-zip-compressed" -> ArchiveFormat.ZIP
            "application/x-7z-compressed" -> ArchiveFormat.SEVEN_Z
            "application/x-tar" -> ArchiveFormat.TAR
            "application/gzip", "application/x-gzip" -> ArchiveFormat.GZIP
            "application/x-bzip2" -> ArchiveFormat.BZIP2
            "application/x-xz" -> ArchiveFormat.XZ
            else -> null
        }

    private fun keepReadPermissions(data: Intent) {
        val hasReadGrant = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        if (!hasReadGrant) return
        selectedUris(data).forEach { uri ->
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // A temporary SAF grant may still be active.
            }
        }
    }

    private fun keepFolderPermission(uri: Uri, returnedFlags: Int) {
        val flags = returnedFlags and (
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        try { contentResolver.takePersistableUriPermission(uri, flags) }
        catch (_: Exception) { /* Some providers issue temporary-only grants. */ }
    }

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun humanSize(bytes: Long): String {
        if (bytes < 1024L) return bytes.toString() + " بایت"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        while (value >= 1024.0 && index < units.lastIndex) {
            value /= 1024.0
            index++
        }
        return String.format(Locale.US, "%.1f %s", value, units[index])
    }

    private fun showStatus(message: String, error: Boolean) {
        if (!::status.isInitialized) return
        status.text = message
        status.setTextColor(if (error) ERROR else MUTED)
    }

    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(PANEL, dp(18).toFloat(), STROKE)
    }

    private fun makeText(value: String, size: Float, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.END
            textDirection = View.TEXT_DIRECTION_RTL
            includeFontPadding = true
        }

    private fun button(id: Int, title: String, bg: Int, fg: Int, click: () -> Unit) =
        Button(this).apply {
            this.id = id
            text = title
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(fg)
            minHeight = dp(52)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(bg, dp(13).toFloat())
            stateListAnimator = null
            setOnClickListener { click() }
        }

    private fun rounded(color: Int, radius: Float, outline: Int? = null) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
            outline?.let { setStroke(dp(1), it) }
        }

    private fun marginTop(value: Int) = LinearParams(-1, -2).apply { topMargin = value }
    private fun marginBottom(value: Int) = LinearParams(-1, -2).apply { bottomMargin = value }
    private fun LinearParams(width: Int, height: Int, weight: Float = 0f) =
        LinearLayout.LayoutParams(width, height, weight)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        uiDestroyed = true
        // Every Activity instance owns this executor. Configuration changes also
        // destroy the old instance, so always stop its worker to avoid leaking it.
        activeTask?.cancel(true)
        activeTask = null
        worker.shutdownNow()
        mediaOperationToken++
        stopMediaProgress()
        try { activeTransformer?.cancel() } catch (_: Exception) { }
        activeTransformer = null
        mediaTempFile?.delete()
        mediaTempFile = null
        mediaOutputUri?.let(::deleteCreatedDocument)
        mediaOutputUri = null
        super.onDestroy()
    }

    private fun Window.configureBars() {
        statusBarColor = Color.TRANSPARENT
        navigationBarColor = Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            isNavigationBarContrastEnforced = false
            isStatusBarContrastEnforced = false
        }
    }

    private class SafSink(context: Context, treeUri: Uri) : ArchiveSink {
        private val resolver = context.contentResolver
        private val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("پوشه مقصد قابل دسترسی نیست.")

        override fun createDirectory(relativePath: String) {
            val safe = ArchivePathPolicy.safeEntryPath(relativePath)
                ?: throw IOException("نام پوشه داخل آرشیو معتبر نیست.")
            ensurePath(safe.split('/'))
        }

        override fun openFile(relativePath: String): OutputStream {
            val safe = ArchivePathPolicy.safeEntryPath(relativePath)
                ?: throw IOException("نام فایل داخل آرشیو معتبر نیست.")
            val parts = safe.split('/')
            val parent = ensurePath(parts.dropLast(1))
            val name = ArchivePathPolicy.uniqueFileName(parts.last()) { parent.findFile(it) != null }
            val file = parent.createFile("application/octet-stream", name)
                ?: throw IOException("ساخت فایل " + name + " در مقصد ممکن نیست.")
            return resolver.openOutputStream(file.uri, "w")
                ?: throw IOException("نوشتن فایل " + name + " ممکن نیست.")
        }

        private fun ensurePath(parts: List<String>): DocumentFile {
            var current = root
            parts.forEach { part ->
                if (part.isNotBlank()) {
                    val found = current.findFile(part)
                    current = when {
                        found == null -> current.createDirectory(part)
                            ?: throw IOException("ساخت پوشه " + part + " ممکن نیست.")
                        found.isDirectory -> found
                        else -> throw IOException("نام پوشه با یک فایل هم‌نام است: " + part)
                    }
                }
            }
            return current
        }
    }

    companion object {
        private const val REQ_FILES = 1101
        private const val REQ_FOLDER = 1102
        private const val REQ_CREATE = 1103
        private const val REQ_ARCHIVE = 1104
        private const val REQ_DESTINATION = 1105
        private const val REQ_IMAGE_FILES = 1106
        private const val REQ_IMAGE_DESTINATION = 1107
        private const val REQ_PDF_FILES = 1108
        private const val REQ_PDF_DESTINATION = 1109
        private const val REQ_MEDIA_FILE = 1110
        private const val REQ_MEDIA_OUTPUT = 1111
        private const val MAX_PDF_BATCH = 50
        private const val MAX_FOLDER_DEPTH = 48

        private val BG = Color.rgb(8, 17, 29)
        private val PANEL = Color.rgb(17, 31, 47)
        private val STROKE = Color.rgb(39, 59, 78)
        private val ACCENT = Color.rgb(98, 230, 181)
        private val SECONDARY = Color.rgb(35, 57, 79)
        private val WHITE = Color.rgb(241, 247, 250)
        private val MUTED = Color.rgb(170, 186, 199)
        private val ERROR = Color.rgb(255, 135, 135)
        private val WARNING = Color.rgb(255, 202, 120)
    }
}
