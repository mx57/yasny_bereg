package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.PhysiologicalReadingEntity
import com.example.data.local.WellnessDiaryEntity
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

private const val NOT_ENOUGH_DATA_TEXT =
    "Данных пока мало — заполните дневник или добавьте замеры, и здесь появится динамика."

private val CHART_PERIODS_DAYS = listOf(7, 30, 90)

/**
 * Карточка «Динамика показателей»: мини-графики по данным дневника самочувствия
 * и журнала замеров. Все графики рисуются чистым Compose Canvas, без библиотек.
 */
@Composable
fun TrendChartsCard(
    diaryEntries: List<WellnessDiaryEntity>,
    vitalsReadings: List<PhysiologicalReadingEntity>
) {
    var selectedPeriodDays by remember { mutableIntStateOf(30) }

    // Тяга к алкоголю — из дневника самочувствия.
    val cravingPoints = remember(diaryEntries, selectedPeriodDays) {
        dailyAverages(
            rawReadings = diaryEntries.map { entry ->
                entry.timestampMillis to entry.cravingLevel.toFloat()
            },
            periodDays = selectedPeriodDays
        )
    }

    // Сон — из дневника самочувствия.
    val sleepPoints = remember(diaryEntries, selectedPeriodDays) {
        dailyAverages(
            rawReadings = diaryEntries.map { entry ->
                entry.timestampMillis to entry.sleepHours
            },
            periodDays = selectedPeriodDays
        )
    }

    // Пульс — только замеры, где пульс реально измерялся.
    val pulsePoints = remember(vitalsReadings, selectedPeriodDays) {
        dailyAverages(
            rawReadings = vitalsReadings
                .filter { reading -> reading.heartRateBpm > 0 }
                .map { reading ->
                    reading.timestampMillis to reading.heartRateBpm.toFloat()
                },
            periodDays = selectedPeriodDays
        )
    }

    // Давление — только замеры, где указаны и верхнее, и нижнее значение.
    val validBpReadings = remember(vitalsReadings) {
        vitalsReadings.filter { reading ->
            reading.systolicBp > 0 && reading.diastolicBp > 0
        }
    }
    val systolicPoints = remember(validBpReadings, selectedPeriodDays) {
        dailyAverages(
            rawReadings = validBpReadings.map { reading ->
                reading.timestampMillis to reading.systolicBp.toFloat()
            },
            periodDays = selectedPeriodDays
        )
    }
    val diastolicPoints = remember(validBpReadings, selectedPeriodDays) {
        dailyAverages(
            rawReadings = validBpReadings.map { reading ->
                reading.timestampMillis to reading.diastolicBp.toFloat()
            },
            periodDays = selectedPeriodDays
        )
    }

    val cravingAverageText =
        "Среднее за период: ${formatOneDecimal(averageOfValues(cravingPoints.map { it.second }))}"
    val sleepAverageText =
        "Среднее за период: ${formatOneDecimal(averageOfValues(sleepPoints.map { it.second }))} ч"
    val pulseAverageText =
        "Среднее за период: ${formatOneDecimal(averageOfValues(pulsePoints.map { it.second }))} уд/мин"
    val bpAverageText =
        "Среднее за период: " +
            "${formatWhole(averageOfValues(systolicPoints.map { it.second }))}/" +
            "${formatWhole(averageOfValues(diastolicPoints.map { it.second }))} мм рт. ст."

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trends_card"),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Timeline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Динамика показателей",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Значения усредняются за каждый день. Чем больше записей — тем точнее динамика.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Период:",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CHART_PERIODS_DAYS.forEach { days ->
                    FilterChip(
                        selected = selectedPeriodDays == days,
                        onClick = { selectedPeriodDays = days },
                        label = { Text(text = "$days дней") },
                        modifier = Modifier.testTag("trends_period_$days")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 1. Тяга к алкоголю.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("trends_chart_craving")
            ) {
                if (cravingPoints.size >= 2) {
                    MiniLineChart(
                        points = cravingPoints,
                        label = "Тяга (0–10)",
                        valueSuffix = "",
                        periodAverageText = cravingAverageText
                    )
                } else {
                    NotEnoughDataNotice(metricLabel = "Тяга (0–10)")
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // 2. Сон.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("trends_chart_sleep")
            ) {
                if (sleepPoints.size >= 2) {
                    MiniLineChart(
                        points = sleepPoints,
                        label = "Сон, ч",
                        valueSuffix = " ч",
                        periodAverageText = sleepAverageText
                    )
                } else {
                    NotEnoughDataNotice(metricLabel = "Сон, ч")
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // 3. Пульс.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("trends_chart_pulse")
            ) {
                if (pulsePoints.size >= 2) {
                    MiniLineChart(
                        points = pulsePoints,
                        label = "Пульс, уд/мин",
                        valueSuffix = "",
                        periodAverageText = pulseAverageText
                    )
                } else {
                    NotEnoughDataNotice(metricLabel = "Пульс, уд/мин")
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // 4. Давление: две линии на общей шкале.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("trends_chart_bp")
            ) {
                if (systolicPoints.size >= 2 && diastolicPoints.size >= 2) {
                    MiniBloodPressureChart(
                        systolicPoints = systolicPoints,
                        diastolicPoints = diastolicPoints,
                        label = "Давление: сист./диаст.",
                        valueSuffix = " мм рт. ст.",
                        periodAverageText = bpAverageText
                    )
                } else {
                    NotEnoughDataNotice(metricLabel = "Давление: сист./диаст.")
                }
            }
        }
    }
}

/**
 * Мини-график одной метрики: линия по дням, точки, пунктир среднего за период.
 * Подписи (название, текущее значение, среднее) рисуются обычными Text
 * вне Canvas — внутри канвы только сама линия.
 */
@Composable
private fun MiniLineChart(
    points: List<Pair<Long, Float>>,
    label: String,
    valueSuffix: String,
    periodAverageText: String
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val averageLineColor = MaterialTheme.colorScheme.outline
    val currentValue = points.lastOrNull()?.second

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (currentValue != null) {
                Text(
                    text = "Сейчас: ${formatCurrentValue(currentValue)}$valueSuffix",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
        ) {
            // Честное поведение: меньше двух точек — ничего не рисуем.
            if (points.size < 2) return@Canvas

            val values = points.map { it.second }
            val minValue = values.minOrNull() ?: 0f
            val maxValue = values.maxOrNull() ?: 0f
            val range = maxValue - minValue
            val hasSpread = range > 0.0001f
            val safeRange = if (hasSpread) range else 1f

            val horizontalInset = 6.dp.toPx()
            val verticalInset = 6.dp.toPx()
            val usableWidth = size.width - horizontalInset * 2f
            val usableHeight = size.height - verticalInset * 2f
            val stepX = usableWidth / (points.size - 1).toFloat()

            val yAt: (Float) -> Float = { value: Float ->
                if (hasSpread) {
                    verticalInset + (1f - (value - minValue) / safeRange) * usableHeight
                } else {
                    verticalInset + usableHeight / 2f
                }
            }

            val linePath = Path()
            points.forEachIndexed { index, point ->
                val x = horizontalInset + stepX * index
                val y = yAt(point.second)
                if (index == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
            }
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 2.dp.toPx())
            )

            // Пунктирная линия среднего — только когда точек достаточно.
            if (points.size >= 3) {
                val averageY = yAt(averageOfValues(values))
                val averagePath = Path()
                averagePath.moveTo(horizontalInset, averageY)
                averagePath.lineTo(size.width - horizontalInset, averageY)
                drawPath(
                    path = averagePath,
                    color = averageLineColor,
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                    )
                )
            }

            // Небольшие точки на каждом дне.
            points.forEachIndexed { index, point ->
                drawCircle(
                    color = lineColor,
                    radius = 3.dp.toPx(),
                    center = Offset(horizontalInset + stepX * index, yAt(point.second))
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = periodAverageText,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * График давления: две линии (верхнее — primary, нижнее — secondary)
 * на общей шкале, с маленькой легендой и пунктирами средних.
 */
@Composable
private fun MiniBloodPressureChart(
    systolicPoints: List<Pair<Long, Float>>,
    diastolicPoints: List<Pair<Long, Float>>,
    label: String,
    valueSuffix: String,
    periodAverageText: String
) {
    val systolicColor = MaterialTheme.colorScheme.primary
    val diastolicColor = MaterialTheme.colorScheme.secondary
    val currentSystolic = systolicPoints.lastOrNull()?.second
    val currentDiastolic = diastolicPoints.lastOrNull()?.second

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (currentSystolic != null && currentDiastolic != null) {
                Text(
                    text = "Сейчас: " +
                        "${formatWhole(currentSystolic)}/${formatWhole(currentDiastolic)}$valueSuffix",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
        ) {
            // Общая шкала по дням обеих линий.
            val allDays = (systolicPoints.map { it.first } + diastolicPoints.map { it.first })
                .distinct()
                .sorted()
            if (allDays.size < 2) return@Canvas

            val allValues = systolicPoints.map { it.second } + diastolicPoints.map { it.second }
            val minValue = allValues.minOrNull() ?: 0f
            val maxValue = allValues.maxOrNull() ?: 0f
            val range = maxValue - minValue
            val hasSpread = range > 0.0001f
            val safeRange = if (hasSpread) range else 1f

            val horizontalInset = 6.dp.toPx()
            val verticalInset = 6.dp.toPx()
            val usableWidth = size.width - horizontalInset * 2f
            val usableHeight = size.height - verticalInset * 2f

            val xAt: (Long) -> Float = { day: Long ->
                val index = allDays.indexOf(day)
                horizontalInset + usableWidth * index / (allDays.size - 1).toFloat()
            }

            val yAt: (Float) -> Float = { value: Float ->
                if (hasSpread) {
                    verticalInset + (1f - (value - minValue) / safeRange) * usableHeight
                } else {
                    verticalInset + usableHeight / 2f
                }
            }

            val drawSeries: (List<Pair<Long, Float>>, Color) -> Unit =
                { points: List<Pair<Long, Float>>, lineColor: Color ->
                    if (points.isNotEmpty()) {
                        val seriesPath = Path()
                        points.forEachIndexed { index, point ->
                            val x = xAt(point.first)
                            val y = yAt(point.second)
                            if (index == 0) seriesPath.moveTo(x, y) else seriesPath.lineTo(x, y)
                        }
                        drawPath(
                            path = seriesPath,
                            color = lineColor,
                            style = Stroke(width = 2.dp.toPx())
                        )

                        if (points.size >= 3) {
                            val averageY = yAt(averageOfValues(points.map { it.second }))
                            val averagePath = Path()
                            averagePath.moveTo(horizontalInset, averageY)
                            averagePath.lineTo(size.width - horizontalInset, averageY)
                            drawPath(
                                path = averagePath,
                                color = lineColor,
                                style = Stroke(
                                    width = 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                                )
                            )
                        }

                        points.forEach { point ->
                            drawCircle(
                                color = lineColor,
                                radius = 3.dp.toPx(),
                                center = Offset(xAt(point.first), yAt(point.second))
                            )
                        }
                    }
                }

            drawSeries(systolicPoints, systolicColor)
            drawSeries(diastolicPoints, diastolicColor)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(systolicColor)
            )
            Text(
                text = "верхнее",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(diastolicColor)
            )
            Text(
                text = "нижнее",
                style = MaterialTheme.typography.titleMedium
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = periodAverageText,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Честное состояние нехватки данных: подпись метрики и пояснение вместо графика.
 */
@Composable
private fun NotEnoughDataNotice(metricLabel: String) {
    Text(
        text = metricLabel,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = NOT_ENOUGH_DATA_TEXT,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * Группировка замеров по календарным дням со средним за день,
 * только последние periodDays дней, по возрастанию времени.
 */
private fun dailyAverages(
    rawReadings: List<Pair<Long, Float>>,
    periodDays: Int
): List<Pair<Long, Float>> {
    if (rawReadings.isEmpty()) return emptyList()
    val startMillis = periodStartMillis(periodDays)
    return rawReadings
        .map { reading -> normalizeToDayStart(reading.first) to reading.second }
        .filter { dayAndValue -> dayAndValue.first >= startMillis }
        .groupBy { dayAndValue -> dayAndValue.first }
        .map { entry -> entry.key to averageOfValues(entry.value.map { it.second }) }
        .sortedBy { it.first }
}

/** Полночь календарного дня, к которому относится отметка времени. */
private fun normalizeToDayStart(timestampMillis: Long): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = timestampMillis
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

/** Полночь дня, с которой начинается выбранный период (сегодня минус periodDays - 1). */
private fun periodStartMillis(periodDays: Int): Long {
    val calendar = Calendar.getInstance()
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    calendar.add(Calendar.DAY_OF_YEAR, -(periodDays - 1))
    return calendar.timeInMillis
}

private fun averageOfValues(values: List<Float>): Float {
    if (values.isEmpty()) return 0f
    var sum = 0f
    values.forEach { value -> sum += value }
    return sum / values.size
}

/** Текущее значение: целое без запятой, иначе один знак после запятой. */
private fun formatCurrentValue(value: Float): String {
    val rounded = value.roundToInt()
    return if (abs(value - rounded) < 0.05f) {
        rounded.toString()
    } else {
        formatOneDecimal(value)
    }
}

/** Один знак после запятой с русской запятой: 7.5 -> «7,5». */
private fun formatOneDecimal(value: Float): String {
    val safeValue = if (value.isNaN() || value < 0f) 0f else value
    val tenths = (safeValue * 10f).roundToInt()
    return "${tenths / 10},${tenths % 10}"
}

/** Целое число без дробной части. */
private fun formatWhole(value: Float): String = value.roundToInt().toString()
