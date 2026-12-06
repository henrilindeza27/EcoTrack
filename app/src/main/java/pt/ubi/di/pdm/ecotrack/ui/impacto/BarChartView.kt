package pt.ubi.di.pdm.ecotrack.ui.impacto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import com.google.android.material.color.MaterialColors
import kotlin.math.max

/**
 * Gráfico de barras desenhado à mão (sem bibliotecas): barras de cantos arredondados, rótulo por
 * baixo e, sem dados, o texto [emptyText]. Cores só do tema. A descrição para leitores de ecrã é
 * definida por quem usa (`contentDescription`).
 */
class BarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    private var values: List<Double> = emptyList()
    private var labels: List<String> = emptyList()
    private var emptyText: String = ""

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    fun setData(values: List<Double>, labels: List<String>, emptyText: String) {
        this.values = values
        this.labels = labels
        this.emptyText = emptyText
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = resolveSize(dp(160f).toInt(), heightMeasureSpec)
        setMeasuredDimension(resolveSize(dp(200f).toInt(), widthMeasureSpec), h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return
        val primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
        val track = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHigh)
        val onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant)
        labelPaint.color = onSurface
        labelPaint.textSize = sp(12f)
        emptyPaint.color = onSurface
        emptyPaint.textSize = sp(14f)

        val labelBand = sp(12f) + dp(8f)
        val top = dp(4f)
        val bottom = height - labelBand
        val maxValue = values.max()
        val hasData = maxValue > 0.0
        val slot = width.toFloat() / values.size
        val barWidth = minOf(slot * 0.6f, dp(36f))
        val radius = dp(6f)
        val minBar = dp(4f)

        values.forEachIndexed { i, v ->
            val cx = slot * i + slot / 2
            val barHeight = if (hasData && v > 0.0) max(minBar, ((bottom - top) * (v / maxValue)).toFloat()) else minBar
            barPaint.color = if (v > 0.0) primary else track
            rect.set(cx - barWidth / 2, bottom - barHeight, cx + barWidth / 2, bottom)
            canvas.drawRoundRect(rect, radius, radius, barPaint)
            labels.getOrNull(i)?.let { canvas.drawText(it, cx, height - dp(4f), labelPaint) }
        }
        if (!hasData) canvas.drawText(emptyText, width / 2f, (top + bottom) / 2, emptyPaint)
    }
}
