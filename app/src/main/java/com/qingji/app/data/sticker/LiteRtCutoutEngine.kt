package com.qingji.app.data.sticker

import android.graphics.RectF
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * LiteRT 纯本地抠图引擎（W11）：用独立 `com.google.ai.edge.litert:litert`
 * 的 [Interpreter] 跑按需下载的 U2Netp d0 `.tflite` 模型。
 * 严禁换 play-services 版 LiteRT——那个依赖 GMS，无 GMS 手机直接失效；
 * ML Kit 主路（GMS）按 mulin 2026-12-28 口径原样不动，本引擎只接
 * 原 ONNX Runtime 的离线降级位。
 *
 * 保守配置：CPU、最高 4 线程、不开 GPU delegate（厂商 OpenCL 驱动在
 * Android 36 上有崩溃史）。旧版只开 2 线程是 U2 比 ML Kit 慢的主因
 * 之一（2026-12-28 提速）：U2Netp 是逐像素卷积，4 线程在大小核
 * 机型上仍留一半核心给前台，子进程隔离与熔断不变。输入/输出
 * ByteBuffer 建引擎时分配一次复用，不再每张图重新 allocateDirect。
 * 输入/输出张量 shape 现读：NHWC/NCHW 自动转置，logits 自动 sigmoid。
 * 只在 `:u2netp` 子进程里实例化，Native 崩溃不带走主进程。
 */
class LiteRtCutoutEngine(
    modelFile: File,
    threads: Int = minOf(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
) : LocalCutoutEngine {

    override val runtimeVersion: String = RUNTIME_VERSION

    private val interpreter: Interpreter
    override val inputSize: Int
    private val expectsNchw: Boolean
    private val outputCount: Int
    // 复用缓冲：inferMask 由子进程 sessionLock 串行调用，Interpreter
    // 本身也不支持并发 run，复用安全；每张图省两次 direct 分配。
    private val inputBuffer: ByteBuffer
    private val outputBuffer: ByteBuffer

    init {
        val options = Interpreter.Options().apply {
            setNumThreads(threads.coerceIn(1, 4))
        }
        interpreter = Interpreter(mapModelFile(modelFile), options)
        val inShape = interpreter.getInputTensor(0).shape()
        require(inShape.size == 4) {
            "不支持的输入张量 rank：${inShape.contentToString()}"
        }
        // [1,3,H,W]=NCHW；[1,H,W,3]=NHWC。边长取空间维。
        expectsNchw = inShape[1] == 3 && inShape[3] != 3
        inputSize = if (expectsNchw) inShape[2] else inShape[1]
        require(inputSize > 0) { "模型输入边长异常：${inShape.contentToString()}" }
        val outShape = interpreter.getOutputTensor(0).shape()
        outputCount = outShape.fold(1) { acc, v -> acc * v }
        require(outputCount >= inputSize * inputSize) {
            "模型输出不完整：${outShape.contentToString()}"
        }
        inputBuffer = ByteBuffer
            .allocateDirect(inputSize * inputSize * 3 * 4)
            .order(ByteOrder.nativeOrder())
        outputBuffer = ByteBuffer
            .allocateDirect(outputCount * 4)
            .order(ByteOrder.nativeOrder())
    }

    override fun inferMask(
        rgbNormalized: FloatArray,
        isNchw: Boolean,
        bbox: RectF?
    ): FloatArray {
        val plane = inputSize * inputSize
        require(rgbNormalized.size >= plane * 3) {
            "输入数据不完整 ${rgbNormalized.size}"
        }
        val ordered = when {
            isNchw == expectsNchw -> rgbNormalized
            isNchw -> CutoutTensorOps.chwToHwc(rgbNormalized, plane)
            else -> CutoutTensorOps.hwcToChw(rgbNormalized, plane)
        }
        inputBuffer.clear()
        inputBuffer.asFloatBuffer().put(ordered, 0, plane * 3)
        inputBuffer.rewind()
        outputBuffer.clear()
        interpreter.run(inputBuffer, outputBuffer)
        outputBuffer.rewind()

        val raw = FloatArray(plane)
        outputBuffer.asFloatBuffer().get(raw, 0, plane)
        return CutoutTensorOps.sigmoidIfLogits(raw)
    }

    override fun close() {
        runCatching { interpreter.close() }
    }

    private fun mapModelFile(file: File): MappedByteBuffer {
        FileInputStream(file).use { fis ->
            val channel = fis.channel
            return channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
        }
    }

    companion object {
        const val RUNTIME_VERSION = "litert:1.4.1"
    }
}
