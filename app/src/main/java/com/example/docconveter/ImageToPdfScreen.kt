package com.example.docconveter

import android.content.Context
import android.content.Intent
import android.content.ActivityNotFoundException
import android.widget.Toast
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageToPdfScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedImages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var isProcessing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    var showPdfSuccessDialog by remember {
        mutableStateOf(false)
    }

    var createdPdfUri by remember {
        mutableStateOf<Uri?>(null)
    }


    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedImages = (selectedImages + uris).distinct()
            statusMessage = null
        }
    }


    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { outputUri ->

        if (outputUri != null) {
            isProcessing = true
            statusMessage = null

            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        createPdfFromImages(
                            context = context,
                            imageUris = selectedImages,
                            outputUri = outputUri
                        )
                    }
                }

                isProcessing = false

                statusMessage = if (result.isSuccess) {
                    "PDF created successfully!"
                } else {
                    "Unable to create PDF: ${
                        result.exceptionOrNull()?.localizedMessage ?: "Unknown error"
                    }"
                }

                if (result.isSuccess) {
                    createdPdfUri = outputUri
                    showPdfSuccessDialog = true
                    selectedImages = emptyList()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Image to PDF",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = "Go back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            Spacer(modifier = Modifier.height(25.dp))

            Icon(
                imageVector = Icons.Default.PictureAsPdf,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(65.dp)
            )

            Spacer(modifier = Modifier.height(15.dp))

            Text(
                text = "Convert Images to PDF",
                fontSize = 23.sp,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Select multiple images and combine them into one PDF document.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 21.sp
            )

            Spacer(modifier = Modifier.height(30.dp))

            OutlinedButton(
                onClick = {
                    imagePicker.launch(arrayOf("image/*"))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(55.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    Icons.Default.AddPhotoAlternate,
                    contentDescription = null
                )

                Spacer(modifier = Modifier.width(10.dp))

                Text("Select Images")
            }

            Spacer(modifier = Modifier.height(20.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${selectedImages.size}",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Text(
                        text = "Images selected",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (selectedImages.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(15.dp))

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 300.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(
                                items = selectedImages,
                                key = { _, uri -> uri.toString() }
                            ) { index, uri ->

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SelectedImageThumbnail(
                                        uri = uri,
                                        modifier = Modifier
                                            .size(68.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )

                                    Spacer(modifier = Modifier.width(14.dp))

                                    Column(
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = "Image ${index + 1}",
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )

                                        Text(
                                            text = "Selected",
                                            color = Color(0xFF16A34A),
                                            fontSize = 12.sp
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            selectedImages = selectedImages.filterIndexed { itemIndex, _ ->
                                                itemIndex != index
                                            }
                                            statusMessage = null
                                        },
                                        enabled = !isProcessing
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Remove image ${index + 1}",
                                            tint = Color(0xFFD32F2F)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        TextButton(
                            onClick = {
                                selectedImages = emptyList()
                                statusMessage = null
                            },
                            enabled = !isProcessing
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Clear selection")
                        }
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "No images selected yet",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(25.dp))

            Button(
                onClick = {
                    savePdfLauncher.launch("DocConveter_Images.pdf")
                },
                enabled = selectedImages.isNotEmpty() && !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(55.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Creating PDF...")
                } else {
                    Icon(
                        Icons.Default.PictureAsPdf,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Create PDF")
                }
            }

            statusMessage?.let { message ->
                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = message,
                    color = if (message.startsWith("PDF created")) {
                        Color(0xFF168344)
                    } else {
                        Color(0xFFD32F2F)
                    },
                    fontSize = 13.sp
                )
            }
        }
    }
    if (showPdfSuccessDialog) {
        AlertDialog(
            onDismissRequest = {
                showPdfSuccessDialog = false
            },
            title = {
                Text("PDF Created Successfully!")
            },
            text = {
                Text(
                    "Your PDF has been saved successfully. " +
                            "Would you like to open it now?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPdfSuccessDialog = false

                        createdPdfUri?.let { uri ->
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(
                                    uri,
                                    "application/pdf"
                                )
                                addFlags(
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }

                            try {
                                context.startActivity(intent)
                            } catch (e: ActivityNotFoundException) {
                                Toast.makeText(
                                    context,
                                    "No PDF viewer installed.",
                                    Toast.LENGTH_LONG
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
                        showPdfSuccessDialog = false
                    }
                ) {
                    Text("Later")
                }
            }
        )
    }
}

@Composable
private fun SelectedImageThumbnail(
    uri: Uri,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val thumbnail by produceState<Bitmap?>(
        initialValue = null,
        key1 = uri
    ) {
        val loadedBitmap = withContext(Dispatchers.IO) {
            runCatching {
                decodeThumbnail(context, uri)
            }.getOrNull()
        }

        value = loadedBitmap

        awaitDispose {
            loadedBitmap?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    if (thumbnail != null && !thumbnail!!.isRecycled) {
        Image(
            bitmap = thumbnail!!.asImageBitmap(),
            contentDescription = "Selected image thumbnail",
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = modifier.background(
                MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(10.dp)
            ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.AddPhotoAlternate,
                contentDescription = "Image preview unavailable",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun decodeThumbnail(
    context: Context,
    uri: Uri,
    maxSize: Int = 240
): Bitmap? {
    val resolver = context.contentResolver

    try {
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }

        val boundsDecoded = resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }

        if (boundsDecoded == null &&
            (bounds.outWidth <= 0 || bounds.outHeight <= 0)
        ) {
            Log.e(
                "DocConveterThumbnail",
                "Unable to read image dimensions: $uri"
            )
            return null
        }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            Log.e("DocConveterThumbnail", "Invalid dimensions: $uri")
            return null
        }

        var sampleSize = 1

        while (
            maxOf(
                bounds.outWidth / (sampleSize * 2),
                bounds.outHeight / (sampleSize * 2)
            ) >= maxSize
        ) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }

        val bitmap = resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        }

        if (bitmap == null) {
            Log.e(
                "DocConveterThumbnail",
                "Bitmap decoding returned null: $uri"
            )
            return null
        }

        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_UNDEFINED
                )
            } ?: ExifInterface.ORIENTATION_UNDEFINED
        }.getOrElse {
            Log.w(
                "DocConveterThumbnail",
                "Could not read EXIF orientation: $uri",
                it
            )
            ExifInterface.ORIENTATION_UNDEFINED
        }

        val matrix = Matrix()

        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                matrix.setScale(-1f, 1f)

            ExifInterface.ORIENTATION_ROTATE_180 ->
                matrix.setRotate(180f)

            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_90 ->
                matrix.setRotate(90f)

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_270 ->
                matrix.setRotate(-90f)

            else -> return bitmap
        }

        return Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            true
        ).also { corrected ->
            if (corrected !== bitmap) {
                bitmap.recycle()
            }
        }

    } catch (e: Exception) {
        Log.e(
            "DocConveterThumbnail",
            "Thumbnail loading failed for: $uri",
            e
        )
        return null
    }
}
private fun createPdfFromImages(
    context: Context,
    imageUris: List<Uri>,
    outputUri: Uri
) {
    require(imageUris.isNotEmpty()) {
        "Please select at least one image."
    }

    val pdfDocument = PdfDocument()

    try {
        imageUris.forEachIndexed { index, uri ->

            val bitmap = decodeImage(context, uri)

            try {
                val pageInfo = PdfDocument.PageInfo.Builder(
                    595,
                    842,
                    index + 1
                ).create()

                val page = pdfDocument.startPage(pageInfo)

                try {
                    val margin = 28f
                    val pageWidth = 595f
                    val pageHeight = 842f

                    val availableWidth = pageWidth - 2 * margin
                    val availableHeight = pageHeight - 2 * margin

                    val scale = minOf(
                        availableWidth / bitmap.width.toFloat(),
                        availableHeight / bitmap.height.toFloat()
                    )

                    val scaledWidth = bitmap.width * scale
                    val scaledHeight = bitmap.height * scale

                    val left = (pageWidth - scaledWidth) / 2f
                    val top = (pageHeight - scaledHeight) / 2f

                    val destination = RectF(
                        left,
                        top,
                        left + scaledWidth,
                        top + scaledHeight
                    )

                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        isFilterBitmap = true
                    }

                    page.canvas.drawBitmap(
                        bitmap,
                        null,
                        destination,
                        paint
                    )
                } finally {
                    pdfDocument.finishPage(page)
                }

            } finally {
                bitmap.recycle()
            }
        }

        // Write the completed PDF to the selected destination.
        val outputStream = requireNotNull(
            context.contentResolver.openOutputStream(outputUri, "wt")
        ) {
            "Unable to open the destination file."
        }

        outputStream.use { stream ->
            pdfDocument.writeTo(stream)
            stream.flush()
        }


    } finally {
        pdfDocument.close()
    }
}




private fun decodeImage(
    context: Context,
    uri: Uri
): Bitmap {

    val imageBytes = context.contentResolver
        .openInputStream(uri)
        ?.use { it.readBytes() }
        ?: throw IllegalStateException(
            "Cannot open image. Provider: ${uri.authority}"
        )

    // Read image dimensions without decoding the full bitmap.
    val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }

    BitmapFactory.decodeByteArray(
        imageBytes,
        0,
        imageBytes.size,
        bounds
    )

    require(bounds.outWidth > 0 && bounds.outHeight > 0) {
        "Unsupported or corrupted image: ${uri.lastPathSegment}"
    }

    // Decode the image with the existing sampling strategy.
    val options = BitmapFactory.Options().apply {
        inSampleSize = calculateSampleSize(
            bounds.outWidth,
            bounds.outHeight
        )
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }

    val decodedBitmap = BitmapFactory.decodeByteArray(
        imageBytes,
        0,
        imageBytes.size,
        options
    ) ?: throw IllegalStateException(
        "Unable to decode image: ${uri.lastPathSegment}"
    )

    // Read EXIF orientation metadata.
    val orientation = runCatching {
        ExifInterface(imageBytes.inputStream())
            .getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
    }.getOrDefault(ExifInterface.ORIENTATION_UNDEFINED)

    val matrix = Matrix()

    // Apply the correct transformation.
    when (orientation) {

        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
            matrix.setScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_ROTATE_180 -> {
            matrix.setRotate(180f)
        }

        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.setRotate(180f)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_ROTATE_90 -> {
            matrix.setRotate(90f)
        }

        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_ROTATE_270 -> {
            matrix.setRotate(-90f)
        }

        else -> {
            // Normal or undefined orientation.
            return decodedBitmap
        }
    }

    // Create the correctly oriented bitmap.
    return try {
        Bitmap.createBitmap(
            decodedBitmap,
            0,
            0,
            decodedBitmap.width,
            decodedBitmap.height,
            matrix,
            true
        ).also { correctedBitmap ->
            if (correctedBitmap !== decodedBitmap) {
                decodedBitmap.recycle()
            }
        }
    } catch (exception: Exception) {
        decodedBitmap.recycle()
        throw exception
    }
}

private fun calculateSampleSize(
    width: Int,
    height: Int
): Int {
    var sampleSize = 1

    while (
        width / (sampleSize * 2) >= 1400 &&
        height / (sampleSize * 2) >= 1400
    ) {
        sampleSize *= 2
    }

    return sampleSize
}