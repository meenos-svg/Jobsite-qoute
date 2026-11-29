package com.example.domain

import com.example.data.EstimateStatus
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar

data class WinRateMonth(
    val label: String,
    val sent: Int,
    val won: Int,
    val denied: Int
)

data class WinRateSummary(
    val months: List<WinRateMonth>,
    val sentTotal: Int,
    val wonTotal: Int,
    val deniedTotal: Int,
    /** Won ÷ (won + denied); null until at least one quote has been decided. */
    val closeRatePct: Int?,
    val averageWonJob: BigDecimal?
)

/** Quotes sent, won and denied per month (by the estimate's created date). */
object WinRateCalculator {

    data class Quote(val status: EstimateStatus, val createdAtMs: Long, val total: BigDecimal)

    private val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun calculate(quotes: List<Quote>, monthsBack: Int = 6, nowMs: Long = System.currentTimeMillis()): WinRateSummary {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val nowKey = cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH)
        val firstKey = nowKey - (monthsBack - 1)

        fun keyOf(ms: Long): Int {
            val c = Calendar.getInstance().apply { timeInMillis = ms }
            return c.get(Calendar.YEAR) * 12 + c.get(Calendar.MONTH)
        }

        val inRange = quotes.filter { keyOf(it.createdAtMs) in firstKey..nowKey }
        fun isSent(s: EstimateStatus) = s != EstimateStatus.DRAFT
        fun isWon(s: EstimateStatus) = s == EstimateStatus.WON_IN_PROGRESS || s == EstimateStatus.COMPLETED

        val months = (firstKey..nowKey).map { key ->
            val q = inRange.filter { keyOf(it.createdAtMs) == key }
            WinRateMonth(
                label = monthNames[key % 12],
                sent = q.count { isSent(it.status) },
                won = q.count { isWon(it.status) },
                denied = q.count { it.status == EstimateStatus.DENIED }
            )
        }
        val won = inRange.filter { isWon(it.status) }
        val deniedTotal = inRange.count { it.status == EstimateStatus.DENIED }
        val decided = won.size + deniedTotal
        return WinRateSummary(
            months = months,
            sentTotal = inRange.count { isSent(it.status) },
            wonTotal = won.size,
            deniedTotal = deniedTotal,
            closeRatePct = if (decided > 0) Math.round(won.size * 100.0 / decided).toInt() else null,
            averageWonJob = if (won.isNotEmpty()) {
                won.fold(BigDecimal.ZERO) { a, q -> a.add(q.total) }
                    .divide(BigDecimal(won.size), 2, RoundingMode.HALF_UP)
            } else null
        )
    }
}
