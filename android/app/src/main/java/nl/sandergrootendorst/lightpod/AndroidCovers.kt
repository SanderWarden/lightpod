package nl.sandergrootendorst.lightpod

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

/**
 * Verkleint een hoesje met Androids BitmapFactory tot hooguit 160 pixels, als PNG (ImageIO op iOS).
 * Verschil met iOS: de draaiing uit EXIF-gegevens wordt niet toegepast; hoesjes van podcasts hebben die zelden.
 */
fun shrinkCover(data: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = Covers.sampleSize(bounds.outWidth, bounds.outHeight) }
    val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
    val (width, height) = Covers.size(bitmap.width, bitmap.height)
    val thumbnail = if (width == bitmap.width && height == bitmap.height) bitmap
    else Bitmap.createScaledBitmap(bitmap, width, height, true)
    val output = ByteArrayOutputStream()
    return if (thumbnail.compress(Bitmap.CompressFormat.PNG, 100, output)) output.toByteArray() else null
}
