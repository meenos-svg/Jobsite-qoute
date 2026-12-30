package com.example.domain

import com.example.data.GlobalSettings

/** The move from a flat $75 an hour to $65, with $92 for plumbing (Phillip, 2026-12-29). Offered once, never done by itself. */
object RateSwitch {
    const val OLD = 75.0
    const val NEW = 65.0

    fun offer(settings: GlobalSettings, isAdmin: Boolean, keptOld: Boolean): Boolean =
        isAdmin && !keptOld && kotlin.math.abs(settings.hourlyLaborRate - OLD) < 0.005
}
