package com.playnest.player.ai

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Color
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs a single-image float RGB super-resolution ONNX model on the device. */
class OnnxSuperResolver(private val model: EnhancementModel) : AutoCloseable {
    private enum class Layout { NCHW, NHWC }

    private val environment = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(2)
        setInterOpNumThreads(1)
    }
    private val session: OrtSession = try {
        environment.createSession(model.file.absolutePath, options)
    } catch (error: Throwable) {
        runCatching { options.close() }
        throw error
    }
    private lateinit var inputName: String
    private lateinit var outputName: String
    private lateinit var layout: Layout
    private var fixedWidth = 0
    private var fixedHeight = 0
    private var closed = false

    init {
        try {
            inputName = session.inputNames.singleOrNull()
                ?: throw IOException("Enhancement model must have exactly one input")
            outputName = session.outputNames.singleOrNull()
                ?: throw IOException("Enhancement model must have exactly one output")
            val inputInfo = (session.inputInfo[inputName]?.info as? TensorInfo)
                ?: throw IOException("Enhancement model input is not a tensor")
            if (inputInfo.type != OnnxJavaType.FLOAT) {
                throw IOException("Enhancement model input must be float32")
            }
            val inputShape = inputInfo.shape
            if (inputShape.size != 4 || inputShape[0] !in longArrayOf(1L, -1L)) {
                throw IOException("Expected one RGB image tensor with shape [1,3,H,W] or [1,H,W,3]")
            }
            val nchw = inputShape[1] == 3L
            val nhwc = inputShape[3] == 3L
            if (nchw == nhwc) {
                throw IOException("Enhancement model must have an unambiguous three-channel RGB layout")
            }
            layout = if (nchw) Layout.NCHW else Layout.NHWC
            fixedWidth = when (layout) {
                Layout.NCHW -> inputShape[3].toIntDimension("width")
                Layout.NHWC -> inputShape[2].toIntDimension("width")
            }
            fixedHeight = when (layout) {
                Layout.NCHW -> inputShape[2].toIntDimension("height")
                Layout.NHWC -> inputShape[1].toIntDimension("height")
            }
            if (fixedWidth > MAX_INPUT_DIMENSION || fixedHeight > MAX_INPUT_DIMENSION ||
                fixedWidth.toLong() * fixedHeight > MAX_INPUT_PIXELS
            ) {
                throw IOException("Model input dimensions exceed the safety limit")
            }
        } catch (error: Throwable) {
            runCatching { session.close() }
            runCatching { options.close() }
            throw error
        }
    }

    fun upscale(source: Bitmap, isCancelled: () -> Boolean = { false }): Bitmap {
        if (source.width < 1 || source.height < 1) throw IOException("Cannot enhance an empty frame")
        if (isCancelled()) throw AiTaskCancelledException()
        val input = boundInput(source)
        var inputTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            val (expectedWidth, expectedHeight) = when {
                fixedWidth > 0 && fixedHeight > 0 -> fixedWidth to fixedHeight
                fixedWidth > 0 -> fixedWidth to kotlin.math.round(
                    input.height.toDouble() * fixedWidth / input.width,
                ).toInt().coerceAtLeast(1)
                fixedHeight > 0 -> kotlin.math.round(
                    input.width.toDouble() * fixedHeight / input.height,
                ).toInt().coerceAtLeast(1) to fixedHeight
                else -> input.width to input.height
            }
            if (expectedWidth > MAX_INPUT_DIMENSION || expectedHeight > MAX_INPUT_DIMENSION ||
                expectedWidth.toLong() * expectedHeight > MAX_INPUT_PIXELS
            ) {
                throw IOException("Resized model input exceeds the safety limit")
            }
            val resized = if (input.width != expectedWidth || input.height != expectedHeight) {
                Bitmap.createScaledBitmap(input, expectedWidth, expectedHeight, true)
            } else {
                input
            }
            try {
                val tensor = makeInputTensor(resized, isCancelled)
                inputTensor = tensor
                if (isCancelled()) throw AiTaskCancelledException()
                val runResult = session.run(mapOf(inputName to tensor))
                result = runResult
                val optional = runResult.get(outputName)
                if (!optional.isPresent) throw IOException("Enhancement model returned no output")
                val outputTensor = optional.get() as? OnnxTensor
                    ?: throw IOException("Enhancement model output is not a tensor")
                return readOutput(outputTensor, resized.width, resized.height, isCancelled)
            } finally {
                if (resized !== input) resized.recycle()
            }
        } finally {
            runCatching { result?.close() }
            runCatching { inputTensor?.close() }
            if (input !== source) input.recycle()
        }
    }

    private fun makeInputTensor(bitmap: Bitmap, isCancelled: () -> Boolean): OnnxTensor {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val plane = bitmap.width * bitmap.height
        val buffer = ByteBuffer.allocateDirect(plane * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (y in 0 until bitmap.height) {
            if ((y and 31) == 0 && isCancelled()) throw AiTaskCancelledException()
            for (x in 0 until bitmap.width) {
                val color = pixels[y * bitmap.width + x]
                val red = normalize(Color.red(color), model.inputRange)
                val green = normalize(Color.green(color), model.inputRange)
                val blue = normalize(Color.blue(color), model.inputRange)
                when (layout) {
                    Layout.NCHW -> {
                        val offset = y * bitmap.width + x
                        buffer.put(offset, red)
                        buffer.put(plane + offset, green)
                        buffer.put(2 * plane + offset, blue)
                    }
                    Layout.NHWC -> {
                        val offset = (y * bitmap.width + x) * 3
                        buffer.put(offset, red)
                        buffer.put(offset + 1, green)
                        buffer.put(offset + 2, blue)
                    }
                }
            }
        }
        buffer.rewind()
        val shape = when (layout) {
            Layout.NCHW -> longArrayOf(1L, 3L, bitmap.height.toLong(), bitmap.width.toLong())
            Layout.NHWC -> longArrayOf(1L, bitmap.height.toLong(), bitmap.width.toLong(), 3L)
        }
        return OnnxTensor.createTensor(environment, buffer, shape)
    }

    private fun readOutput(
        tensor: OnnxTensor,
        inputWidth: Int,
        inputHeight: Int,
        isCancelled: () -> Boolean,
    ): Bitmap {
        val info = tensor.info
        if (info.type != OnnxJavaType.FLOAT && info.type != OnnxJavaType.FLOAT16 &&
            info.type != OnnxJavaType.BFLOAT16
        ) {
            throw IOException("Enhancement model output must be floating point")
        }
        val shape = info.shape
        if (shape.size != 4 || shape[0] != 1L) {
            throw IOException("Expected one enhanced image tensor")
        }
        val nchw = shape[1] == 3L
        val nhwc = shape[3] == 3L
        if (nchw == nhwc) {
            throw IOException("Enhanced output must have an unambiguous three-channel RGB layout")
        }
        val outputLayout = if (nchw) Layout.NCHW else Layout.NHWC
        val width = when (outputLayout) {
            Layout.NCHW -> shape[3]
            Layout.NHWC -> shape[2]
        }.toIntDimension("output width")
        val height = when (outputLayout) {
            Layout.NCHW -> shape[2]
            Layout.NHWC -> shape[1]
        }.toIntDimension("output height")
        if (width < inputWidth || height < inputHeight || width % inputWidth != 0 ||
            height % inputHeight != 0 || width / inputWidth != height / inputHeight
        ) {
            throw IOException("Model output is not a uniform integer upscale of its input")
        }
        if (width > MAX_OUTPUT_DIMENSION || height > MAX_OUTPUT_DIMENSION ||
            width.toLong() * height > MAX_OUTPUT_PIXELS
        ) {
            throw IOException("Enhanced frame exceeds the memory safety limit")
        }
        val floatBuffer = tensor.floatBuffer
            ?: throw IOException("Enhanced output is not readable as floats")
        val expectedValues = width.toLong() * height * 3L
        // Validate the native buffer size before allocating a Java array for a user-supplied model.
        if (floatBuffer.remaining().toLong() != expectedValues) {
            throw IOException("Enhanced output has an unexpected element count")
        }
        val basePosition = floatBuffer.position()
        fun valueAt(index: Int): Float = floatBuffer.get(basePosition + index)
        if (isCancelled()) throw AiTaskCancelledException()
        val pixels = IntArray(width * height)
        val plane = width * height
        for (y in 0 until height) {
            if ((y and 31) == 0 && isCancelled()) throw AiTaskCancelledException()
            for (x in 0 until width) {
                val offset = y * width + x
                val red: Float
                val green: Float
                val blue: Float
                if (outputLayout == Layout.NCHW) {
                    red = valueAt(offset)
                    green = valueAt(plane + offset)
                    blue = valueAt(2 * plane + offset)
                } else {
                    red = valueAt(offset * 3)
                    green = valueAt(offset * 3 + 1)
                    blue = valueAt(offset * 3 + 2)
                }
                pixels[offset] = 0xFF000000.toInt() or
                    (denormalize(red, model.outputRange) shl 16) or
                    (denormalize(green, model.outputRange) shl 8) or
                    denormalize(blue, model.outputRange)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun boundInput(source: Bitmap): Bitmap {
        val pixelScale = kotlin.math.sqrt(
            MAX_INPUT_PIXELS.toDouble() / (source.width.toDouble() * source.height.toDouble()),
        ).toFloat()
        val scale = minOf(
            1f,
            MAX_INPUT_DIMENSION.toFloat() / source.width,
            MAX_INPUT_DIMENSION.toFloat() / source.height,
            pixelScale,
        )
        if (scale >= 1f) return source
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    private fun normalize(value: Int, range: AiValueRange): Float = when (range) {
        AiValueRange.ZERO_TO_ONE -> value / 255f
        AiValueRange.ZERO_TO_255 -> value.toFloat()
        AiValueRange.MINUS_ONE_TO_ONE -> value / 127.5f - 1f
    }

    private fun denormalize(value: Float, range: AiValueRange): Int {
        if (!value.isFinite()) return 0
        val scaled = when (range) {
            AiValueRange.ZERO_TO_ONE -> value * 255f
            AiValueRange.ZERO_TO_255 -> value
            AiValueRange.MINUS_ONE_TO_ONE -> (value + 1f) * 127.5f
        }
        return scaled.coerceIn(0f, 255f).toInt().coerceIn(0, 255)
    }

    private fun Long.toIntDimension(label: String): Int {
        if (this <= 0L || this > Int.MAX_VALUE) {
            if (this == -1L) return 0
            throw IOException("Invalid $label in model tensor")
        }
        return toInt()
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { session.close() }
        runCatching { options.close() }
    }

    companion object {
        const val MAX_INPUT_DIMENSION = 2_048
        const val MAX_INPUT_PIXELS = 4_000_000
        const val MAX_OUTPUT_DIMENSION = 4_096
        const val MAX_OUTPUT_PIXELS = 8_000_000
    }
}
