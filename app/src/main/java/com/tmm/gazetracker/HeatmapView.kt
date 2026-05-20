package com.tmm.gazetracker

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View

/**
 * HeatmapView — кастомный View, который:
 *  1. Делит экран на 6 одинаковых зон (3 колонки × 2 строки).
 *  2. Накапливает количество взглядов (гейз-поинтов) в каждой зоне.
 *  3. Рисует тепловую карту:
 *       • Красный   (альфа ∝ количество) — сильное внимание  (> highThreshold)
 *       • Зелёный   (альфа ∝ количество) — среднее внимание  (> lowThreshold)
 *       • Синий     (фиксированная низкая альфа) — слабое     (≥ 1 посещение)
 *       • Прозрачный — зона без взглядов
 *  4. Поверх заливки рисует сетку зон и счётчики посещений.
 *
 * Пороги [lowThreshold, highThreshold] устанавливаются интерактивно
 * через setFixationThreshold().
 *
 * Алгоритм расчёта цвета (Beer-Lambert-подобная аппроксимация):
 *   alpha = min(255, visits * ALPHA_PER_VISIT)
 * где ALPHA_PER_VISIT = 255 / (highThreshold * 2)
 * → при visits = highThreshold альфа ≈ 127; при visits = highThreshold*2 → 255
 */
class HeatmapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private const val COLS = 3
        private const val ROWS = 2
        private const val ZONE_COUNT = COLS * ROWS

        // Цвета зон (только RGB; альфа рассчитывается динамически)
        private val COLOR_STRONG = Color.RED
        private val COLOR_MEDIUM = Color.GREEN
        private val COLOR_WEAK = Color.BLUE

        // Фиксированная альфа для «слабого» внимания
        private const val WEAK_ALPHA = 60
        // Шаг нарастания альфы на каждый визит для средней/сильной зоны
        private const val ALPHA_STEP = 8
    }

    // Счётчики посещений для каждой из 6 зон
    private val visitCounts = IntArray(ZONE_COUNT) { 0 }

    // Пороги (устанавливаются снаружи через setFixationThreshold)
    private var lowThreshold = 5   // >= low → зелёный
    private var highThreshold = 15 // >= high → красный

    // Paint-объекты
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 3f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 48f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 255, 255)
        textSize = 28f
        textAlign = Paint.Align.CENTER
    }

    /**
     * Добавляет точку взгляда: определяет зону и увеличивает счётчик.
     */
    fun addGazePoint(point: PointF) {
        if (width == 0 || height == 0) return
        val zoneW = width.toFloat() / COLS
        val zoneH = height.toFloat() / ROWS
        val col = (point.x / zoneW).toInt().coerceIn(0, COLS - 1)
        val row = (point.y / zoneH).toInt().coerceIn(0, ROWS - 1)
        val idx = row * COLS + col
        visitCounts[idx]++
        invalidate()
    }

    /** Сбрасывает все счётчики и перерисовывает View. */
    fun reset() {
        visitCounts.fill(0)
        invalidate()
    }

    /**
     * Устанавливает нижний порог фиксации.
     * highThreshold автоматически = lowThreshold * 3.
     */
    fun setFixationThreshold(low: Int) {
        lowThreshold = low.coerceAtLeast(1)
        highThreshold = (low * 3).coerceAtLeast(lowThreshold + 1)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val zoneW = width.toFloat() / COLS
        val zoneH = height.toFloat() / ROWS

        for (i in 0 until ZONE_COUNT) {
            val col = i % COLS
            val row = i / COLS
            val left = col * zoneW
            val top = row * zoneH
            val rect = RectF(left, top, left + zoneW, top + zoneH)

            val visits = visitCounts[i]

            // --- Заливка зоны ---
            if (visits > 0) {
                val (baseColor, alpha) = when {
                    visits >= highThreshold -> {
                        val a = (ALPHA_STEP * (visits - highThreshold) + 127)
                            .coerceIn(127, 220)
                        Pair(COLOR_STRONG, a)
                    }
                    visits >= lowThreshold -> {
                        val a = (ALPHA_STEP * (visits - lowThreshold) + 60)
                            .coerceIn(60, 127)
                        Pair(COLOR_MEDIUM, a)
                    }
                    else -> Pair(COLOR_WEAK, WEAK_ALPHA)
                }
                fillPaint.color = baseColor
                fillPaint.alpha = alpha
                fillPaint.style = Paint.Style.FILL
                canvas.drawRect(rect, fillPaint)
            }

            // --- Рамка зоны ---
            canvas.drawRect(rect, borderPaint)

            // --- Номер зоны (мелко, вверху-слева) ---
            canvas.drawText(
                "З${i + 1}",
                left + 30f,
                top + 36f,
                labelPaint
            )

            // --- Счётчик посещений (крупно, по центру) ---
            canvas.drawText(
                visits.toString(),
                left + zoneW / 2f,
                top + zoneH / 2f + 18f,
                textPaint
            )

            // --- Метка уровня внимания ---
            val label = when {
                visits >= highThreshold -> "СИЛЬНОЕ"
                visits >= lowThreshold  -> "СРЕДНЕЕ"
                visits > 0              -> "СЛАБОЕ"
                else                    -> ""
            }
            if (label.isNotEmpty()) {
                canvas.drawText(
                    label,
                    left + zoneW / 2f,
                    top + zoneH * 0.75f,
                    labelPaint
                )
            }
        }
    }
}
