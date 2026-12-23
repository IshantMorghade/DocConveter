
package com.example.docconveter

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import com.tom_roush.pdfbox.io.MemoryUsageSetting


import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Rect

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject


import java.io.File
import java.io.FileOutputStream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LARGE_PDF_WARNING_BYTES = 50L * 1024L * 1024L
private const val VERY_LARGE_PDF_WARNING_BYTES = 100L * 1024L * 1024L


private fun compressPdf(
    inputFile: File,
    outputFile: File,
    level: String
) {
    val quality = when (level) {
        "Low" -> 85
        "Medium" -> 70
        else -> 50
    }

    val maxDimension = when (level) {
        "Low" -> 2400
        "Medium" -> 1800
        else -> 1400
    }

    PDDocument.load(
        inputFile,
        MemoryUsageSetting.setupTempFileOnly()
    ).use { document ->

        val processedImages = mutableSetOf<COSStream>()
        val processedForms = mutableSetOf<COSStream>()

        fun processResources(
            resources: com.tom_roush.pdfbox.pdmodel.PDResources,
            depth: Int = 0
        ) {
            if (depth > 20) return

            val names = resources.xObjectNames.toList()

            for (name in names) {
                val xObject = try {
                    resources.getXObject(name)
                } catch (_: Exception) {
                    continue
                }

                when (xObject) {

                    is PDImageXObject -> {

                        if (!processedImages.add(xObject.cosObject)) {
                            continue
                        }

                        if (
                            xObject.softMask != null ||
                            xObject.mask != null
                        ) {
                            continue
                        }

                        // Decode at a reduced resolution instead of
                        // loading the complete original image.
                        val sourceMaxDimension = maxOf(
                            xObject.width,
                            xObject.height
                        )

                        val subsampling = (
                                sourceMaxDimension.toDouble() /
                                        maxDimension.toDouble()
                                ).let {
                                kotlin.math.ceil(it).toInt()
                            }.coerceAtLeast(1)

                        val originalBitmap = try {
                            xObject.getImage(null, subsampling)
                        } catch (_: Exception) {
                            null
                        } ?: continue

                        var rgbBitmap: Bitmap? = null

                        try {
                            val scale = minOf(
                                1f,
                                maxDimension.toFloat() /
                                        maxOf(
                                            originalBitmap.width,
                                            originalBitmap.height
                                        )
                            )

                            val targetWidth = (
                                    originalBitmap.width * scale
                                    ).toInt().coerceAtLeast(1)

                            val targetHeight = (
                                    originalBitmap.height * scale
                                    ).toInt().coerceAtLeast(1)

                            // Create only one output bitmap.
                            rgbBitmap = Bitmap.createBitmap(
                                targetWidth,
                                targetHeight,
                                Bitmap.Config.RGB_565
                            )

                            Canvas(rgbBitmap!!).apply {
                                drawColor(AndroidColor.WHITE)

                                drawBitmap(
                                    originalBitmap,
                                    null,
                                    Rect(
                                        0,
                                        0,
                                        targetWidth,
                                        targetHeight
                                    ),
                                    null
                                )
                            }

                            // Encode directly from Bitmap.
                            // Avoids the explicit ByteArrayOutputStream
                            // and toByteArray() copy.
                            val compressedImage =
                                JPEGFactory.createFromImage(
                                    document,
                                    rgbBitmap!!,
                                    quality / 100f
                                )

                            resources.put(name, compressedImage)

                        } finally {
                            rgbBitmap?.takeUnless {
                                it.isRecycled
                            }?.recycle()

                            originalBitmap.takeUnless {
                                it.isRecycled
                            }?.recycle()
                        }
                    }

                    is PDFormXObject -> {

                        if (!processedForms.add(xObject.cosObject)) {
                            continue
                        }

                        val formResources = xObject.resources

                        if (formResources != null) {
                            processResources(
                                formResources,
                                depth + 1
                            )
                        }
                    }
                }
            }
        }

        for (page in document.pages) {
            val resources = page.resources ?: continue
            processResources(resources)
        }

        document.save(outputFile)
    }
}

private fun formatPdfSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"

        bytes < 1024 * 1024 ->
            String.format("%.2f KB", bytes / 1024.0)

        else ->
            String.format(
                "%.2f MB",
                bytes / (1024.0 * 1024.0)
            )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfCompressionScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme

    var selectedPdf by remember {
        mutableStateOf<Uri?>(null)
    }

    var pdfName by remember {
        mutableStateOf("")
    }

    var originalSize by remember {
        mutableLongStateOf(0L)
    }

    var pageCount by remember {
        mutableIntStateOf(0)
    }

    var compressionLevel by remember {
        mutableStateOf("Medium")
    }

    var showSuccessDialog by remember {
        mutableStateOf(false)
    }

    var compressedPdfUri by remember {
        mutableStateOf<Uri?>(null)
    }

    var isLoading by remember {
        mutableStateOf(false)
    }

    var errorMessage by remember {
        mutableStateOf("")
    }

    var compressionReduced by remember {
        mutableStateOf(false)
    }

    val shouldWarnAboutLargePdf = originalSize > LARGE_PDF_WARNING_BYTES
    val isVeryLargePdf = originalSize > VERY_LARGE_PDF_WARNING_BYTES

    // PDF output destination picker
    val pdfSaver = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/pdf"
        )
    ) { uri ->

        val sourceUri = selectedPdf

        if (uri != null && sourceUri != null) {

            scope.launch {
                isLoading = true
                errorMessage = ""

                try {
                    val wasCompressed = withContext(Dispatchers.IO) {

                        val sourceFile = File.createTempFile(
                            "docconveter_source_",
                            ".pdf",
                            context.cacheDir
                        )

                        val candidateFile = File.createTempFile(
                            "docconveter_candidate_",
                            ".pdf",
                            context.cacheDir
                        )

                        try {
                            val copiedBytes = context.contentResolver
                                .openInputStream(sourceUri)
                                ?.use { input ->
                                    FileOutputStream(sourceFile).use { output ->
                                        input.copyTo(output)
                                    }
                                }
                                ?: throw Exception(
                                    "Unable to open source PDF."
                                )

                            android.util.Log.d(
                                "DocConveterAPI",
                                "Source PDF copied: $copiedBytes bytes, file size: ${sourceFile.length()}"
                            )

                            if (
                                copiedBytes <= 0L ||
                                sourceFile.length() <= 0L
                            ) {
                                throw Exception(
                                    "Unable to read the selected PDF. Please select it again."
                                )
                            }

                            PDFBoxResourceLoader.init(
                                context.applicationContext
                            )

                            compressPdf(
                                sourceFile,
                                candidateFile,
                                compressionLevel
                            )

                            val useCompressedFile =
                                candidateFile.exists() &&
                                        candidateFile.length() > 0L &&
                                        candidateFile.length() < sourceFile.length()

                            val finalFile = if (useCompressedFile) {
                                candidateFile
                            } else {
                                sourceFile
                            }

                            context.contentResolver
                                .openOutputStream(uri)
                                ?.use { output ->
                                    finalFile.inputStream().use { input ->
                                        input.copyTo(output)
                                    }
                                }
                                ?: throw Exception(
                                    "Unable to save output PDF."
                                )

                            useCompressedFile

                        } finally {
                            sourceFile.delete()
                            candidateFile.delete()
                        }
                    }

                    compressionReduced = wasCompressed
                    compressedPdfUri = uri
                    showSuccessDialog = true

                } catch (e: Exception) {

                    try {
                        context.contentResolver.delete(
                            uri,
                            null,
                            null
                        )
                    } catch (cleanupException: Exception) {
                        android.util.Log.w(
                            "DocConveter",
                            "Unable to delete incomplete output file.",
                            cleanupException
                        )
                    }

                    compressedPdfUri = null
                    showSuccessDialog = false

                    errorMessage = e.localizedMessage
                        ?: "Unable to compress PDF."

                } finally {
                    isLoading = false
                }
            }
        }
    }

    // PDF input picker
    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->

        if (uri != null) {

            selectedPdf = uri
            originalSize = 0L
            pageCount = 0
            pdfName = "Selected PDF"
            errorMessage = ""

            scope.launch {
                isLoading = true

                try {
                    val fileInfo = withContext(Dispatchers.IO) {

                        var name = "Selected PDF"
                        var size = 0L

                        context.contentResolver.query(
                            uri,
                            null,
                            null,
                            null,
                            null
                        )?.use { cursor ->

                            val nameIndex = cursor.getColumnIndex(
                                OpenableColumns.DISPLAY_NAME
                            )

                            val sizeIndex = cursor.getColumnIndex(
                                OpenableColumns.SIZE
                            )

                            if (cursor.moveToFirst()) {

                                if (nameIndex >= 0) {
                                    name = cursor.getString(nameIndex)
                                        ?: name
                                }

                                if (
                                    sizeIndex >= 0 &&
                                    !cursor.isNull(sizeIndex)
                                ) {
                                    size = cursor.getLong(sizeIndex)
                                }
                            }
                        }

                        if (size <= 0L) {
                            context.contentResolver
                                .openAssetFileDescriptor(uri, "r")
                                ?.use { descriptor ->
                                    size = descriptor.length
                                }
                        }

                        val pages = readPdfPageCount(context, uri)
                        Triple(name, size, pages)
                    }

                    pdfName = fileInfo.first
                    originalSize = fileInfo.second
                    pageCount = fileInfo.third

                    if (originalSize <= 0L) {
                        errorMessage =
                            "Unable to determine the PDF file size."
                    }

                } catch (e: Exception) {

                    errorMessage = e.localizedMessage
                        ?: "Unable to read the selected PDF."

                    selectedPdf = null

                } finally {
                    isLoading = false
                }
            }
        }
    }

    // Main screen UI
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Compress PDF",
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        enabled = !isLoading
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Go back",
                            tint = colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colorScheme.surface
                )
            )
        },

        bottomBar = {
            Surface(
                color = colorScheme.surface,
                shadowElevation = 8.dp
            ) {
                Button(
                    onClick = {
                        pdfSaver.launch(
                            "DocConveter_Compressed.pdf"
                        )
                    },
                    enabled = selectedPdf != null && !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 20.dp,
                            vertical = 12.dp
                        )
                        .height(55.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = if (isLoading) "Compressing..." else "Compress PDF",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },

        containerColor = colorScheme.background

    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {

            Text(
                text = "Reduce PDF File Size",
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Choose a PDF and select how much compression you need.",
                fontSize = 14.sp,
                color = colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Select PDF button
            OutlinedButton(
                onClick = {
                    pdfPicker.launch(
                        arrayOf("application/pdf")
                    )
                },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(55.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PictureAsPdf,
                    contentDescription = null
                )

                Spacer(modifier = Modifier.width(10.dp))

                Text("Select PDF File")
            }

            if (isLoading) {

                Spacer(modifier = Modifier.height(20.dp))

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = colorScheme.primary
                    )
                }
            }

            if (selectedPdf != null && originalSize > 0L) {

                Spacer(modifier = Modifier.height(20.dp))

                // Selected PDF details
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = colorScheme.surface
                    ),
                    border = BorderStroke(
                        1.dp,
                        colorScheme.outlineVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp)
                    ) {
                        Text(
                            text = pdfName,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = "Original size",
                            fontSize = 13.sp,
                            color = colorScheme.onSurfaceVariant
                        )

                        Text(
                            text = formatPdfSize(originalSize),
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.primary
                        )
                    }
                }

                // Scrollable preview of every PDF page, rendered on demand.
                if (pageCount > 0 && !isLoading) {
                    Spacer(modifier = Modifier.height(20.dp))

                    Text(
                        text = "PDF Pages Preview",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = colorScheme.onBackground
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = colorScheme.surface
                        ),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            colorScheme.outlineVariant
                        )
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 560.dp)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(
                                count = pageCount,
                                key = { pageIndex -> pageIndex }
                            ) { pageIndex ->
                                PdfCompressionPagePreview(
                                    context = context,
                                    pdfUri = selectedPdf,
                                    pageIndex = pageIndex
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Warn for large PDFs, but always allow the user to try compression.
                if (shouldWarnAboutLargePdf) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 12.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = colorScheme.tertiaryContainer
                        )
                    ) {
                        Text(
                            text = if (isVeryLargePdf) {
                                "This PDF is larger than 100 MB. Compression may take significantly longer, use substantial memory, or fail. You can still try to compress it."
                            } else {
                                "This PDF is larger than 50 MB. Compression may take longer, use more memory, or fail. You can still try to compress it."
                            },
                            modifier = Modifier.padding(16.dp),
                            fontSize = 13.sp,
                            color = colorScheme.onTertiaryContainer
                        )
                    }
                }


                // Compression levels

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Compression Level",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onBackground
                )

                Spacer(modifier = Modifier.height(12.dp))

                val levels = listOf("Low", "Medium", "High")

                levels.forEach { level ->

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (compressionLevel == level) {
                                colorScheme.primary.copy(alpha = 0.12f)
                            } else {
                                colorScheme.surface
                            }
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (compressionLevel == level) {
                                colorScheme.primary
                            } else {
                                colorScheme.outlineVariant
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = compressionLevel == level,
                                onClick = {
                                    compressionLevel = level
                                }
                            )

                            Column(
                                modifier = Modifier.padding(vertical = 10.dp)
                            ) {
                                Text(
                                    text = level,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface
                                )

                                Text(
                                    text = when (level) {
                                        "Low" ->
                                            "Prioritize document quality"

                                        "Medium" ->
                                            "Balance quality and file size"

                                        else ->
                                            "Prioritize smaller file size"
                                    },
                                    fontSize = 12.sp,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Error message
            if (errorMessage.isNotEmpty()) {

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = errorMessage,
                    color = Color(0xFFEF5350),
                    fontSize = 13.sp
                )
            }

            // Compression success dialog
            if (showSuccessDialog) {

                AlertDialog(
                    onDismissRequest = {
                        showSuccessDialog = false
                    },

                    title = {
                        Text(
                            text = if (compressionReduced) {
                                "Compression Successful"
                            } else {
                                "PDF Saved Without Reduction"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    },

                    text = {
                        Text(
                            text = if (compressionReduced) {
                                "Your PDF size has been reduced successfully. Would you like to open it now?"
                            } else {
                                "This PDF could not be reduced further. The original file was saved without increasing its size. Would you like to open it?"
                            }
                        )
                    },

                    confirmButton = {
                        TextButton(
                            onClick = {
                                showSuccessDialog = false

                                compressedPdfUri?.let { uri ->

                                    try {
                                        val intent = Intent(
                                            Intent.ACTION_VIEW
                                        ).apply {
                                            setDataAndType(
                                                uri,
                                                "application/pdf"
                                            )

                                            addFlags(
                                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                                            )
                                        }

                                        context.startActivity(
                                            Intent.createChooser(
                                                intent,
                                                "Open compressed PDF"
                                            )
                                        )

                                    } catch (e: ActivityNotFoundException) {

                                        Toast.makeText(
                                            context,
                                            "No PDF viewer installed.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        ) {
                            Text("Open PDF")
                        }
                    },

                    dismissButton = {
                        TextButton(
                            onClick = {
                                showSuccessDialog = false
                            }
                        ) {
                            Text("Done")
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

/**
 * Reads only the page count. It does not render or retain page bitmaps.
 */
private fun readPdfPageCount(
    context: Context,
    uri: Uri
): Int {
    val descriptor = context.contentResolver
        .openFileDescriptor(uri, "r")
        ?: throw IllegalStateException("Unable to open selected PDF.")

    descriptor.use { fileDescriptor ->
        val renderer = PdfRenderer(fileDescriptor)
        try {
            return renderer.pageCount.also { count ->
                require(count > 0) { "This PDF does not contain any pages." }
            }
        } finally {
            renderer.close()
        }
    }
}

@Composable
private fun PdfCompressionPagePreview(
    context: Context,
    pdfUri: Uri?,
    pageIndex: Int
) {
    val pageResult by produceState<Result<Bitmap>?>(
        initialValue = null,
        key1 = pdfUri,
        key2 = pageIndex
    ) {
        value = if (pdfUri == null) {
            Result.failure(IllegalStateException("PDF is unavailable."))
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    renderPdfCompressionPreview(context, pdfUri, pageIndex)
                }
            }
        }
    }

    val bitmap = pageResult?.getOrNull()

    DisposableEffect(bitmap) {
        onDispose {
            bitmap?.takeUnless { it.isRecycled }?.recycle()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Page ${pageIndex + 1}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(6.dp))

        if (bitmap != null && !bitmap.isRecycled) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Preview of PDF page ${pageIndex + 1}",
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentScale = ContentScale.Fit
            )
        } else if (pageResult == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp
                )
            }
        } else {
            Text(
                text = "Preview unavailable for this page.",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        }
    }
}

private fun renderPdfCompressionPreview(
    context: Context,
    uri: Uri,
    pageIndex: Int
): Bitmap {
    val descriptor = context.contentResolver
        .openFileDescriptor(uri, "r")
        ?: throw IllegalStateException("Unable to open PDF for preview.")

    descriptor.use { fileDescriptor ->
        val renderer = PdfRenderer(fileDescriptor)
        try {
            require(pageIndex in 0 until renderer.pageCount) {
                "Invalid PDF page requested for preview."
            }

            val page = renderer.openPage(pageIndex)
            try {
                val previewWidth = 900
                val previewHeight = (
                        previewWidth.toFloat() * page.height.toFloat() / page.width.toFloat()
                        ).toInt().coerceAtLeast(1)

                val bitmap = Bitmap.createBitmap(
                    previewWidth,
                    previewHeight,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.eraseColor(AndroidColor.WHITE)

                try {
                    page.render(
                        bitmap,
                        null,
                        null,
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                    )
                    return bitmap
                } catch (e: Exception) {
                    bitmap.recycle()
                    throw e
                }
            } finally {
                page.close()
            }
        } finally {
            renderer.close()
        }
    }
}
