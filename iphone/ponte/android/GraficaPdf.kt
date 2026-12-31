package android.graphics.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.ParcelFileDescriptor
import java.io.IOException

class PdfRenderer(fd: ParcelFileDescriptor) : AutoCloseable {
    private val doc = ponte.pdf(fd.file) ?: throw IOException("PDF non leggibile")
    val pageCount get() = doc.count
    fun openPage(i: Int) = Page(doc, i)
    override fun close() = doc.close()
    class Page internal constructor(private val doc: ponte.Pdf, private val i: Int) : AutoCloseable {
        private val size = doc.size(i); val width get() = size.first; val height get() = size.second
        fun render(b: Bitmap, clip: Any?, m: Matrix?, mode: Int) = doc.draw(i, b)
        override fun close() {}
        companion object { const val RENDER_MODE_FOR_PRINT = 2 }
    }
}
