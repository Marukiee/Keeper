package nl.markmaaktmedia.keeper.convert

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * De bron uit de Oppo-trailer ([OppoTrailerCopy.SRC]) verkleind tot een JPEG van 512 tot 1023 px lang: het decoderen slaat via `inSampleSize` de
 * rest van de DCT over, dus een bron van 50 MP kost een fractie van een seconde en geen 200 MB geheugen. Pixels, geen metadata: de oriëntatie
 * zet [OppoTrailerCopy] er uit het origineel weer bij.
 */
object BitmapSrcShrinker : OppoTrailerCopy.Shrinker {
    /** Zo klein werkt de bewerker nog (gemeten); kleiner is niet geprobeerd. */
    const val EDGE = 512
    private const val QUALITY = 85

    override fun shrink(open: () -> InputStream): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / (sample * 2) >= EDGE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bitmap = open().use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        try {
            val out = ByteArrayOutputStream(64 * 1024)
            return if (bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) out.toByteArray() else null
        } finally {
            bitmap.recycle()
        }
    }
}
