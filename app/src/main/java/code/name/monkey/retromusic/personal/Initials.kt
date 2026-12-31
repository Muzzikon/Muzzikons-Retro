// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

import android.graphics.*
import android.graphics.drawable.Drawable

class Initials(name: String) : Drawable() {
    private val letters = name.split(" ").filter { it.isNotBlank() && it != "&" }
        .take(2).joinToString("") { it.substring(0,it.offsetByCodePoints(0,1)) }.uppercase().take(4)
    private val tone = Color.HSVToColor(floatArrayOf((name.lowercase().hashCode() and 0xffff)%360f, .47f, .52f))
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private var opacity = 255
    override fun draw(canvas: Canvas) {
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val radius = minOf(bounds.width(),bounds.height())/2f
        brush.color = tone
        brush.alpha = opacity
        canvas.drawCircle(x,y,radius,brush)
        brush.color = Color.WHITE
        brush.alpha = opacity
        brush.textSize = radius * .77f
        canvas.drawText(letters,x,y-(brush.ascent()+brush.descent())/2,brush)
    }
    override fun setAlpha(alpha: Int) { opacity=alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { brush.colorFilter=filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
