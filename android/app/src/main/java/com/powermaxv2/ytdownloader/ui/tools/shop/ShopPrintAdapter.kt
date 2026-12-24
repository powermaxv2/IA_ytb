package com.powermaxv2.ytdownloader.ui.tools.shop

import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import com.powermaxv2.ytdownloader.core.shop.ShopSheet

/** Hands a [sheet] to Android's print screen, which scales the A4 page to the paper chosen there. */
internal class ShopPrintAdapter(private val name: String, private val sheet: ShopSheet) : PrintDocumentAdapter() {
    override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
        if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder("$name.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(sheet.pages)
            .build()
        callback.onLayoutFinished(info, false)
    }

    override fun onWrite(pages: Array<out PageRange>?, destination: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
        runCatching { ParcelFileDescriptor.AutoCloseOutputStream(destination).use { sheet.writePdf(it) } }
            .onSuccess { callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }
            .onFailure { callback.onWriteFailed(it.message) }
    }
}
