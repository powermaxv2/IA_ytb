package com.powermaxv2.ytdownloader.core.scan

import android.content.Context
import android.os.Build
import android.os.Process
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer

/** The part of Tesseract's C interface (capi.h) Gulp uses, bound by name through JNA. */
@Suppress("FunctionName")
interface TesseractApi : Library {
    fun TessBaseAPICreate(): Pointer?

    /** Starts from [data], a .traineddata held in memory (nothing to unpack on the phone). 0 = ready. */
    fun TessBaseAPIInit5(
        handle: Pointer, data: ByteArray, dataSize: Int, language: String, mode: Int, configs: Pointer?, configsSize: Int,
        names: Pointer?, values: Pointer?, namesSize: NativeLong, onlyNonDebug: Int,
    ): Int

    fun TessBaseAPISetVariable(handle: Pointer, name: String, value: String): Int
    fun TessBaseAPISetImage(handle: Pointer, pixels: ByteArray, width: Int, height: Int, bytesPerPixel: Int, bytesPerLine: Int)
    fun TessBaseAPISetSourceResolution(handle: Pointer, ppi: Int)

    /** 0 = done; anything else = failed or stopped by the monitor. */
    fun TessBaseAPIRecognize(handle: Pointer, monitor: Pointer?): Int
    fun TessBaseAPIGetTsvText(handle: Pointer, page: Int): Pointer?
    fun TessDeleteText(text: Pointer)
    fun TessBaseAPIClear(handle: Pointer)
    fun TessBaseAPIDelete(handle: Pointer)
    fun TessMonitorCreate(): Pointer?
    fun TessMonitorDelete(monitor: Pointer)
    fun TessMonitorSetCancelFunc(monitor: Pointer, cancel: CancelFunc)
    fun TessMonitorGetProgress(monitor: Pointer): Int

    interface CancelFunc : Callback {
        /** Asked before each line; other than 0 = stop. */
        fun callback(self: Pointer?, words: Int): Byte
    }
}

/**
 * Tesseract 5 (Apache-2.0) with the French model, offline. [model] is a .traineddata file's content. Not for several
 * threads at once: reads are serialised, and [close] waits for the one running.
 */
class TesseractReader(private val api: TesseractApi, model: ByteArray) : TextReader {
    private var handle: Pointer? = null

    init {
        val created = api.TessBaseAPICreate() ?: throw TextReadException(NOT_STARTED)
        if (api.TessBaseAPIInit5(created, model, model.size, LANGUAGE, LSTM_ONLY, null, 0, null, null, NativeLong(0), 0) != 0) {
            api.TessBaseAPIDelete(created)
            throw TextReadException(NOT_STARTED)
        }
        // Sauvola: a threshold per area, for sheets lit unevenly.
        api.TessBaseAPISetVariable(created, "thresholding_method", "2")
        handle = created
    }

    @Synchronized
    override fun read(page: GrayPage, onProgress: (Float) -> Unit, cancelled: () -> Boolean): PageText? {
        val h = handle ?: throw TextReadException(NOT_STARTED)
        val monitor = api.TessMonitorCreate() ?: throw TextReadException(NOT_READ)
        // Held in a variable until the end: the native side does not keep it from being collected.
        var stopped = false
        val cancel = object : TesseractApi.CancelFunc {
            override fun callback(self: Pointer?, words: Int): Byte {
                // An exception must not cross the native code.
                runCatching {
                    onProgress((api.TessMonitorGetProgress(monitor) / LAST_PROGRESS).coerceIn(0f, 1f))
                    stopped = stopped || cancelled()
                }
                return if (stopped) 1 else 0
            }
        }
        try {
            api.TessMonitorSetCancelFunc(monitor, cancel)
            api.TessBaseAPISetImage(h, page.pixels, page.width, page.height, 1, page.width)
            api.TessBaseAPISetSourceResolution(h, (maxOf(page.width, page.height) / A4_INCHES).toInt().coerceIn(70, 600))
            val code = api.TessBaseAPIRecognize(h, monitor)
            if (stopped || cancelled()) return null
            if (code != 0) throw TextReadException(NOT_READ)
            val tsv = api.TessBaseAPIGetTsvText(h, 0) ?: throw TextReadException(NOT_READ)
            val text = try {
                tsv.getString(0, "UTF-8")
            } finally {
                api.TessDeleteText(tsv)
            }
            onProgress(1f)
            return PageLayout.parse(text, page.width, page.height)
        } finally {
            api.TessBaseAPIClear(h)
            api.TessMonitorDelete(monitor)
        }
    }

    @Synchronized
    override fun close() {
        handle?.let { api.TessBaseAPIDelete(it) }
        handle = null
    }

    companion object {
        const val MODEL_ASSET = "tessdata/fra.traineddata"
        private const val LANGUAGE = "fra"

        /** TessOcrEngineMode.OEM_LSTM_ONLY. */
        private const val LSTM_ONLY = 1

        /** The engine's count stops around here: the rest is its last pass, too short to show. */
        private const val LAST_PROGRESS = 70f
        private const val A4_INCHES = 11.7f
        private val NOT_STARTED = tr("La lecture du texte n'a pas pu démarrer sur ce téléphone.")
        private val NOT_READ = tr("Cette page n'a pas pu être lue.")

        /** The engine ships for 64-bit processors only; the function is hidden elsewhere. */
        fun isAvailable(): Boolean = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty() && Process.is64Bit()

        /** Loads the engine and the French model. Blocking. */
        fun open(context: Context): TextReader {
            val api = try {
                System.loadLibrary("leptonica")
                Native.load("tesseract", TesseractApi::class.java)
            } catch (e: LinkageError) {
                throw TextReadException(NOT_STARTED)
            }
            return TesseractReader(api, context.assets.open(MODEL_ASSET).use { it.readBytes() })
        }
    }
}
