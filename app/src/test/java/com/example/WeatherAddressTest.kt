package com.example

import com.example.data.WeatherService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherAddressTest {

    @Test
    fun bareStreetNames_areIncomplete() {
        assertFalse(WeatherService.looksLikeCompleteAddress("7 orman"))
        assertFalse(WeatherService.looksLikeCompleteAddress("628 miller road"))
        assertFalse(WeatherService.looksLikeCompleteAddress("shower replacement"))
    }

    @Test
    fun addressesWithTownStateOrZip_areComplete() {
        assertTrue(WeatherService.looksLikeCompleteAddress("7 Orman Rd, Frostburg"))
        assertTrue(WeatherService.looksLikeCompleteAddress("628 Miller Rd 21532"))
        assertTrue(WeatherService.looksLikeCompleteAddress("628 Miller Rd Frostburg MD"))
    }
}
