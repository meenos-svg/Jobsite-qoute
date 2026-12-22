package com.example

import com.example.data.WeatherService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherAddressTest {

    @Test
    fun bareStreetNames_areIncomplete() {
        assertFalse(WeatherService.looksLikeCompleteAddress("7 orman"))
        assertFalse(WeatherService.looksLikeCompleteAddress("628 sample road"))
        assertFalse(WeatherService.looksLikeCompleteAddress("shower replacement"))
    }

    @Test
    fun addressesWithTownStateOrZip_areComplete() {
        assertTrue(WeatherService.looksLikeCompleteAddress("7 Sample Rd, Testville"))
        assertTrue(WeatherService.looksLikeCompleteAddress("628 Sample Rd 21500"))
        assertTrue(WeatherService.looksLikeCompleteAddress("628 Sample Rd Testville MD"))
    }
}
