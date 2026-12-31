package com.playnest.player.ai

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.io.IOException
import java.nio.ByteBuffer

/** Pixel-format conversion for byte-buffer and flexible-Image MediaCodec paths. */
object VideoFrameConverter {
    enum class EncoderLayout { NV12, I420 }

    data class EncoderColorFormat(
        val codecName: String,
        val value: Int,
        /** Null means the codec chooses the layout described by its input Image. */
        val layout: EncoderLayout?,
    )

    fun decodeToBitmap(
        source: ByteBuffer,
        info: MediaCodec.BufferInfo,
        format: MediaFormat,
    ): Bitmap {
        val data = source.duplicate()
        data.position(0)
        data.limit(data.capacity())
        val end = info.offset.toLong() + info.size.toLong()
        if (info.offset < 0 || info.size <= 0 || end > data.capacity()) {
            throw IOException("Invalid video decoder buffer bounds")
        }
        data.limit(end.toInt())

        val baseWidth = format.getInteger(MediaFormat.KEY_WIDTH)
        val baseHeight = format.getInteger(MediaFormat.KEY_HEIGHT)
        val cropLeft = format.integerOr(MediaFormat.KEY_CROP_LEFT, 0)
        val cropTop = format.integerOr(MediaFormat.KEY_CROP_TOP, 0)
        val cropRight = format.integerOr(MediaFormat.KEY_CROP_RIGHT, baseWidth - 1)
        val cropBottom = format.integerOr(MediaFormat.KEY_CROP_BOTTOM, baseHeight - 1)
        val width = cropRight - cropLeft + 1
        val height = cropBottom - cropTop + 1
        if (baseWidth <= 0 || baseHeight <= 0 || cropLeft < 0 || cropTop < 0 ||
            cropRight < cropLeft || cropBottom < cropTop ||
            cropRight >= baseWidth || cropBottom >= baseHeight ||
            width <= 0 || height <= 0 || width > 4_096 || height > 4_096
        ) {
            throw IOException("Invalid decoded video dimensions or crop rectangle")
        }

        val colorFormat = format.integerOr(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
        )
        val planar = when (colorFormat) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar,
            -> true
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar,
            -> false
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible ->
                throw IOException("Flexible YUV decoder output requires Image plane-stride support")
            else -> throw IOException("Unsupported decoded video color format: $colorFormat")
        }

        val defaultStride = format.integerOr(MediaFormat.KEY_STRIDE, baseWidth)
        val defaultSliceHeight = format.integerOr(MediaFormat.KEY_SLICE_HEIGHT, baseHeight)
        val candidates = listOf(
            YuvLayout(defaultStride, defaultSliceHeight, planar),
            YuvLayout(align(baseWidth, 64), align(baseHeight, 64), planar),
        ).distinct()
        val layout = candidates.firstOrNull { candidate ->
            candidate.supports(cropRight, cropBottom) &&
                candidate.requiredSize(cropRight, cropBottom) <= info.size.toLong()
        } ?: throw IOException("Decoded YUV buffer is smaller than its advertised planes")

        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val sourceX = cropLeft + x
                val sourceY = cropTop + y
                val yIndex = sourceY.toLong() * layout.stride + sourceX
                val luminance = byteAt(data, info.offset, yIndex)
                val chromaX = sourceX / 2
                val chromaY = sourceY / 2
                val u: Int
                val v: Int
                if (planar) {
                    val chromaStride = (layout.stride / 2).coerceAtLeast(1)
                    val chromaPlaneSize = layout.yPlaneSize +
                        chromaStride.toLong() * ((layout.sliceHeight + 1) / 2)
                    val chromaIndex = chromaY.toLong() * chromaStride + chromaX
                    u = byteAt(data, info.offset, layout.yPlaneSize + chromaIndex)
                    v = byteAt(data, info.offset, chromaPlaneSize + chromaIndex)
                } else {
                    val chromaIndex = layout.yPlaneSize +
                        chromaY.toLong() * layout.stride + 2L * chromaX
                    u = byteAt(data, info.offset, chromaIndex)
                    v = byteAt(data, info.offset, chromaIndex + 1L)
                }
                pixels[y * width + x] = yuvToRgb(luminance, u, v)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /** Decodes a flexible YUV image using the plane strides supplied by Android. */
    fun decodeToBitmap(image: Image, format: MediaFormat): Bitmap {
        if (image.format != ImageFormat.YUV_420_888) {
            throw IOException("Unsupported flexible video image format: ${image.format}")
        }
        val planes = image.planes
        if (planes.size < 3) throw IOException("Flexible video image must have Y, U, and V planes")
        val baseWidth = image.width
        val baseHeight = image.height
        val imageCrop = image.cropRect
        val cropLeft = imageCrop?.left ?: format.integerOr(MediaFormat.KEY_CROP_LEFT, 0)
        val cropTop = imageCrop?.top ?: format.integerOr(MediaFormat.KEY_CROP_TOP, 0)
        // Image.cropRect uses an exclusive right/bottom, unlike MediaFormat crop keys.
        val cropRightExclusive = imageCrop?.right
            ?: (format.integerOr(MediaFormat.KEY_CROP_RIGHT, baseWidth - 1) + 1)
        val cropBottomExclusive = imageCrop?.bottom
            ?: (format.integerOr(MediaFormat.KEY_CROP_BOTTOM, baseHeight - 1) + 1)
        val width = cropRightExclusive - cropLeft
        val height = cropBottomExclusive - cropTop
        if (baseWidth <= 0 || baseHeight <= 0 || cropLeft < 0 || cropTop < 0 ||
            cropRightExclusive <= cropLeft || cropBottomExclusive <= cropTop ||
            cropRightExclusive > baseWidth || cropBottomExclusive > baseHeight ||
            width <= 0 || height <= 0 || width > 4_096 || height > 4_096
        ) {
            throw IOException("Invalid flexible video dimensions or crop rectangle")
        }

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        validatePlaneStrides(yPlane, uPlane, vPlane)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val sourceX = cropLeft + x
                val sourceY = cropTop + y
                val luminance = planeByte(
                    yPlane,
                    sourceY.toLong() * yPlane.rowStride + sourceX.toLong() * yPlane.pixelStride,
                )
                val chromaX = sourceX / 2
                val chromaY = sourceY / 2
                val u = planeByte(
                    uPlane,
                    chromaY.toLong() * uPlane.rowStride + chromaX.toLong() * uPlane.pixelStride,
                )
                val v = planeByte(
                    vPlane,
                    chromaY.toLong() * vPlane.rowStride + chromaX.toLong() * vPlane.pixelStride,
                )
                pixels[y * width + x] = yuvToRgb(luminance, u, v)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    fun selectEncoderColorFormat(): EncoderColorFormat {
        val mime = "video/avc"
        val codecList = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
        val encoderName = codecList.findEncoderForFormat(
            android.media.MediaFormat.createVideoFormat(mime, 1280, 720),
        ) ?: throw IOException("This device has no H.264 encoder")
        val info = codecList.codecInfos.firstOrNull { it.name == encoderName }
            ?: throw IOException("This device has no H.264 encoder")
        val capabilities = info.getCapabilitiesForType(mime)
        val supported = capabilities.colorFormats.toSet()
        return when {
            // Prefer an explicit byte layout when one is available. Flexible YUV is handled by
            // the Image overload below rather than being treated as though every device used NV12.
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar in supported ->
                EncoderColorFormat(
                    info.name,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
                    EncoderLayout.NV12,
                )
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar in supported ->
                EncoderColorFormat(
                    info.name,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar,
                    EncoderLayout.NV12,
                )
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar in supported ->
                EncoderColorFormat(
                    info.name,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
                    EncoderLayout.I420,
                )
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar in supported ->
                EncoderColorFormat(
                    info.name,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar,
                    EncoderLayout.I420,
                )
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible in supported ->
                EncoderColorFormat(
                    info.name,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
                    null,
                )
            else -> throw IOException("H.264 encoder does not support a compatible YUV 4:2:0 input")
        }
    }

    fun encode(bitmap: Bitmap, layout: EncoderLayout): ByteArray {
        if (bitmap.width % 2 != 0 || bitmap.height % 2 != 0) {
            throw IOException("H.264 YUV input requires even frame dimensions")
        }
        val width = bitmap.width
        val height = bitmap.height
        val plane = width * height
        val pixels = IntArray(plane)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val yValues = IntArray(plane)
        val uValues = IntArray(plane / 4)
        val vValues = IntArray(plane / 4)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = pixels[y * width + x]
                val (luma, _, _) = rgbToYuv(Color.red(color), Color.green(color), Color.blue(color))
                yValues[y * width + x] = luma
            }
        }
        for (y in 0 until height / 2) {
            for (x in 0 until width / 2) {
                var u = 0
                var v = 0
                repeat(4) { index ->
                    val dx = index % 2
                    val dy = index / 2
                    val color = pixels[(2 * y + dy) * width + 2 * x + dx]
                    val converted = rgbToYuv(Color.red(color), Color.green(color), Color.blue(color))
                    u += converted.second
                    v += converted.third
                }
                uValues[y * (width / 2) + x] = u / 4
                vValues[y * (width / 2) + x] = v / 4
            }
        }
        return when (layout) {
            EncoderLayout.NV12 -> {
                val output = ByteArray(plane + plane / 2)
                for (index in yValues.indices) output[index] = yValues[index].toByte()
                for (index in uValues.indices) {
                    output[plane + index * 2] = uValues[index].toByte()
                    output[plane + index * 2 + 1] = vValues[index].toByte()
                }
                output
            }
            EncoderLayout.I420 -> {
                val output = ByteArray(plane + plane / 2)
                for (index in yValues.indices) output[index] = yValues[index].toByte()
                val chromaPlane = plane / 4
                for (index in uValues.indices) {
                    output[plane + index] = uValues[index].toByte()
                    output[plane + chromaPlane + index] = vValues[index].toByte()
                }
                output
            }
        }
    }

    /** Writes an encoded bitmap into a flexible YUV image without assuming plane contiguity. */
    fun encode(bitmap: Bitmap, image: Image) {
        if (image.format != ImageFormat.YUV_420_888) {
            throw IOException("Unsupported flexible encoder image format: ${image.format}")
        }
        if (image.width <= 0 || image.height <= 0) {
            throw IOException("Flexible encoder image has invalid dimensions")
        }
        val planes = image.planes
        if (planes.size < 3) throw IOException("Flexible encoder image must have Y, U, and V planes")
        validatePlaneStrides(planes[0], planes[1], planes[2])
        val crop = image.cropRect
        val cropLeft = crop?.left ?: 0
        val cropTop = crop?.top ?: 0
        // Image.cropRect has exclusive right/bottom coordinates.
        val cropRight = crop?.right ?: image.width
        val cropBottom = crop?.bottom ?: image.height
        if (cropLeft < 0 || cropTop < 0 || cropRight <= cropLeft || cropBottom <= cropTop ||
            cropRight > image.width || cropBottom > image.height ||
            cropRight - cropLeft != bitmap.width || cropBottom - cropTop != bitmap.height
        ) {
            throw IOException("Flexible encoder image crop does not match the bitmap")
        }
        // A cropped 4:2:0 image must start on a chroma-sample boundary. Without pixels outside
        // the crop, an odd origin cannot be converted losslessly.
        if (cropLeft % 2 != 0 || cropTop % 2 != 0) {
            throw IOException("Flexible encoder crop origin must be aligned to 4:2:0 chroma")
        }
        val packed = encode(bitmap, EncoderLayout.I420)
        val width = bitmap.width
        val height = bitmap.height
        val planeSize = width * height
        val chromaPlaneSize = planeSize / 4
        val chromaWidth = width / 2
        for (y in 0 until height) {
            for (x in 0 until width) {
                val sourceX = cropLeft + x
                val sourceY = cropTop + y
                val index = sourceY.toLong() * planes[0].rowStride +
                    sourceX.toLong() * planes[0].pixelStride
                putPlaneByte(planes[0], index, packed[y * width + x])
            }
        }
        for (y in 0 until height / 2) {
            for (x in 0 until chromaWidth) {
                val chromaIndex = y * chromaWidth + x
                val sourceX = cropLeft / 2 + x
                val sourceY = cropTop / 2 + y
                val uIndex = sourceY.toLong() * planes[1].rowStride +
                    sourceX.toLong() * planes[1].pixelStride
                val vIndex = sourceY.toLong() * planes[2].rowStride +
                    sourceX.toLong() * planes[2].pixelStride
                putPlaneByte(planes[1], uIndex, packed[planeSize + chromaIndex])
                putPlaneByte(planes[2], vIndex, packed[planeSize + chromaPlaneSize + chromaIndex])
            }
        }
    }

    private data class YuvLayout(val stride: Int, val sliceHeight: Int, val planar: Boolean) {
        val yPlaneSize: Long get() = stride.toLong() * sliceHeight

        fun supports(cropRight: Int, cropBottom: Int): Boolean =
            stride > 0 && sliceHeight > 0 && stride > cropRight && sliceHeight > cropBottom

        fun requiredSize(cropRight: Int, cropBottom: Int): Long {
            val maxY = cropBottom.toLong() * stride + cropRight
            val chromaX = cropRight / 2
            val chromaY = cropBottom / 2
            val maxChroma = if (planar) {
                val chromaStride = (stride / 2).coerceAtLeast(1)
                val chromaPlaneSize = yPlaneSize +
                    chromaStride.toLong() * ((sliceHeight + 1) / 2)
                maxOf(
                    yPlaneSize + chromaY.toLong() * chromaStride + chromaX,
                    chromaPlaneSize + chromaY.toLong() * chromaStride + chromaX,
                )
            } else {
                yPlaneSize + chromaY.toLong() * stride + 2L * chromaX + 1L
            }
            return maxOf(maxY, maxChroma) + 1L
        }
    }

    private fun validatePlaneStrides(vararg planes: Image.Plane) {
        planes.forEach { plane ->
            if (plane.rowStride <= 0 || plane.pixelStride <= 0) {
                throw IOException("Flexible YUV plane has an invalid stride")
            }
        }
    }

    private fun planeByte(plane: Image.Plane, index: Long): Int {
        val buffer = plane.buffer.duplicate()
        val position = buffer.position().toLong() + index
        if (index < 0L || position < buffer.position() || position >= buffer.limit()) {
            throw IOException("Flexible YUV plane index is out of bounds")
        }
        return buffer.get(position.toInt()).toInt() and 0xFF
    }

    private fun putPlaneByte(plane: Image.Plane, index: Long, value: Byte) {
        val buffer = plane.buffer.duplicate()
        val position = buffer.position().toLong() + index
        if (index < 0L || position < buffer.position() || position >= buffer.limit()) {
            throw IOException("Flexible YUV plane index is out of bounds")
        }
        buffer.put(position.toInt(), value)
    }

    private fun byteAt(buffer: ByteBuffer, offset: Int, index: Long): Int {
        val position = offset.toLong() + index
        if (position < 0L || position >= buffer.limit()) {
            throw IOException("YUV plane index is out of bounds")
        }
        return buffer.get(position.toInt()).toInt() and 0xFF
    }

    private fun yuvToRgb(y: Int, u: Int, v: Int): Int {
        val c = (y - 16).coerceAtLeast(0)
        val d = u - 128
        val e = v - 128
        val red = clipByte((298 * c + 409 * e + 128) shr 8)
        val green = clipByte((298 * c - 100 * d - 208 * e + 128) shr 8)
        val blue = clipByte((298 * c + 516 * d + 128) shr 8)
        return 0xFF000000.toInt() or (red shl 16) or (green shl 8) or blue
    }

    private fun rgbToYuv(red: Int, green: Int, blue: Int): Triple<Int, Int, Int> {
        val y = clipByte(((66 * red + 129 * green + 25 * blue + 128) shr 8) + 16)
        val u = clipByte(((-38 * red - 74 * green + 112 * blue + 128) shr 8) + 128)
        val v = clipByte(((112 * red - 94 * green - 18 * blue + 128) shr 8) + 128)
        return Triple(y, u, v)
    }

    private fun clipByte(value: Int): Int = value.coerceIn(0, 255)

    private fun align(value: Int, alignment: Int): Int {
        val aligned = (value.toLong() + alignment - 1L) / alignment * alignment
        return aligned.coerceIn(alignment.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    private fun MediaFormat.integerOr(key: String, fallback: Int): Int =
        if (containsKey(key)) getInteger(key) else fallback
}
