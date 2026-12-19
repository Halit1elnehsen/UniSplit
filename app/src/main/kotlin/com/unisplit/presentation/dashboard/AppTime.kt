package com.unisplit.presentation.dashboard

import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

object AppTime {
    val zoneId: ZoneId = ZoneId.of("Europe/Istanbul")

    fun today(clock: Clock = Clock.systemUTC()): LocalDate = LocalDate.now(clock.withZone(zoneId))
}
