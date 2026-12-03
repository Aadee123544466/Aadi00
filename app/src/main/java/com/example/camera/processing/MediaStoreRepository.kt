package com.example.camera.processing

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.ExifInterface
import android.media.Image
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.camera.model.CapturedMediaItem
import com.example.camera.model.ExifMetadataInfo
import com.example.camera.model.ExposureCalculator
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class CaptureExifSpecs(
    val iso: Int,
    val exposureTimeNs: Long,
    val aperture: Float,
    val focalLengthMm: Float,
    val orientationDegrees: Int,
    val whiteBalanceAuto: Boolean,
    val evBias: Float = 0f,
    val processingTag: String = "ARcam 100%"
)

class MediaStoreRepository(private val context: Context) {

    private val relativeFolder = "${Environment.DIRECTORY_PICTURES}/ARcam"

    fun saveJpegBytes(
        bytes: ByteArray,
        baseName: String,
        specs: CaptureExifSpecs? = null
    ): CapturedMediaItem? {
        val displayName = "$baseName.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, relativeFolder)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null

        return try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            }
            if (specs != null) {
                writeExifMetadata(uri, specs)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            CapturedMediaItem(
                uri = uri,
                displayName = displayName,
                mimeType = "image/jpeg",
                isRawDng = false,
                dateTakenMs = System.currentTimeMillis(),
                sizeBytes = bytes.size.toLong(),
                width = bounds.outWidth,
                height = bounds.outHeight
            )
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }

    fun saveBitmap100Percent(
        bitmap: Bitmap,
        baseName: String,
        specs: CaptureExifSpecs?
    ): CapturedMediaItem? {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 100, baos)
        return saveJpegBytes(baos.toByteArray(), baseName, specs)
    }

    fun saveRawDng(
        characteristics: CameraCharacteristics,
        captureResult: TotalCaptureResult,
        rawImage: Image,
        exifOrientation: Int,
        baseName: String
    ): CapturedMediaItem? {
        val displayName = "$baseName.dng"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/x-adobe-dng")
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, relativeFolder)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null

        return try {
            val dngCreator = DngCreator(characteristics, captureResult).apply {
                setOrientation(exifOrientation)
                setDescription("Captured with ARcam 14-bit RAW Engine")
            }
            resolver.openOutputStream(uri)?.use { out ->
                dngCreator.writeImage(out, rawImage)
                out.flush()
            }
            dngCreator.close()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }

            CapturedMediaItem(
                uri = uri,
                displayName = displayName,
                mimeType = "image/x-adobe-dng",
                isRawDng = true,
                dateTakenMs = System.currentTimeMillis(),
                sizeBytes = queryFileSize(uri),
                width = rawImage.width,
                height = rawImage.height
            )
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }

    fun loadAppMedia(): List<CapturedMediaItem> {
        val items = mutableListOf<CapturedMediaItem>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        } else null
        val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf("%ARcam%")
        } else null

        val sortOrder = "${MediaStore.Images.Media.DATE_TAKEN} DESC"
        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "Photo"
                    val mime = cursor.getString(mimeCol) ?: "image/jpeg"
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    val isDng = mime.contains("dng", ignoreCase = true) || name.endsWith(".dng", ignoreCase = true)
                    items.add(
                        CapturedMediaItem(
                            uri = uri,
                            displayName = name,
                            mimeType = mime,
                            isRawDng = isDng,
                            dateTakenMs = cursor.getLong(dateCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol)
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return items
    }

    fun loadBitmapForEditing(uri: Uri, maxEdgePx: Int = 2048): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / sampleSize > maxEdgePx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }

    fun readExifMetadata(item: CapturedMediaItem): ExifMetadataInfo {
        var makeModel = "${Build.MANUFACTURER} ${Build.MODEL}"
        var focal = "—"
        var aperture = "—"
        var shutter = "—"
        var iso = "—"
        var evBias = "0.0 EV"
        var wb = "Auto"
        var colorSpace = if (item.isRawDng) "Linear Bayer RAW (14-bit)" else "sRGB IEC61966-2.1"
        var width = item.width
        var height = item.height

        runCatching {
            context.contentResolver.openInputStream(item.uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)
                if (!model.isNullOrBlank()) {
                    makeModel = listOfNotNull(make, model).joinToString(" ").trim()
                }
                exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0.0 }?.let {
                    focal = String.format(Locale.US, "%.1f mm", it)
                }
                exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0.0 }?.let {
                    aperture = String.format(Locale.US, "f/%.1f", it)
                }
                exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0.0 }?.let { sec ->
                    shutter = ExposureCalculator.formatShutterNs((sec * 1_000_000_000.0).toLong())
                }
                exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let {
                    iso = "ISO $it"
                }
                exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, 0.0).let { bias ->
                    evBias = String.format(Locale.US, "%+.1f EV", bias)
                }
                exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1).let { wbCode ->
                    wb = when (wbCode) {
                        0 -> "Auto WB"
                        1 -> "Manual / Custom"
                        else -> "Auto"
                    }
                }
                val ew = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                val eh = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                if (ew > 0 && eh > 0) {
                    width = ew
                    height = eh
                }
            }
        }

        val mp = if (width > 0 && height > 0) {
            String.format(Locale.US, "%.1f MP", (width.toLong() * height.toLong()) / 1_000_000.0)
        } else "—"
        val sizeMb = item.sizeBytes / (1024.0 * 1024.0)
        val sizeText = if (sizeMb >= 1.0) String.format(Locale.US, "%.2f MB", sizeMb)
        else String.format(Locale.US, "%.0f KB", item.sizeBytes / 1024.0)

        val dateFmt = SimpleDateFormat("MMM dd, yyyy · HH:mm:ss", Locale.getDefault())
        return ExifMetadataInfo(
            fileName = item.displayName,
            fileSizeFormatted = sizeText,
            dimensions = if (width > 0 && height > 0) "$width × $height" else "Full Sensor",
            megapixels = mp,
            formatLabel = if (item.isRawDng) "Adobe DNG RAW" else "JPEG 100% Quality",
            cameraMakeModel = makeModel,
            focalLength = focal,
            aperture = aperture,
            shutterSpeed = shutter,
            iso = iso,
            exposureBias = evBias,
            whiteBalance = wb,
            colorSpace = colorSpace,
            dateCaptured = dateFmt.format(Date(item.dateTakenMs))
        )
    }

    private fun writeExifMetadata(uri: Uri, specs: CaptureExifSpecs) {
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
                exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, specs.processingTag)
                exif.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, specs.iso.toString())
                val sec = specs.exposureTimeNs / 1_000_000_000.0
                exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, String.format(Locale.US, "%.6f", sec))
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", specs.aperture))
                val focalNum = (specs.focalLengthMm * 100).roundToInt()
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "$focalNum/100")
                exif.setAttribute(
                    ExifInterface.TAG_WHITE_BALANCE,
                    if (specs.whiteBalanceAuto) "0" else "1"
                )
                exif.saveAttributes()
            }
        }
    }

    private fun queryFileSize(uri: Uri): Long {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.Images.Media.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getLong(0)
            }
        }
        return 0L
    }

    fun deleteMedia(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    companion object {
        fun degreesToExifOrientation(degrees: Int, isFront: Boolean): Int {
            return if (isFront) {
                when (degrees) {
                    90 -> ExifInterface.ORIENTATION_ROTATE_270
                    180 -> ExifInterface.ORIENTATION_ROTATE_180
                    270 -> ExifInterface.ORIENTATION_ROTATE_90
                    else -> ExifInterface.ORIENTATION_NORMAL
                }
            } else {
                when (degrees) {
                    90 -> ExifInterface.ORIENTATION_ROTATE_90
                    180 -> ExifInterface.ORIENTATION_ROTATE_180
                    270 -> ExifInterface.ORIENTATION_ROTATE_270
                    else -> ExifInterface.ORIENTATION_NORMAL
                }
            }
        }
    }
}
