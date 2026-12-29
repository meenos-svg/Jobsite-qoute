package com.example

import com.example.domain.RoomWords
import com.example.domain.WalkSheet
import com.example.domain.addSaid
import org.junit.Assert.assertEquals
import org.junit.Test

class RoomWordsTest {
    @Test
    fun findsTheRoomUpFront() {
        assertEquals("Bathroom" to "8 by 10. New tub, tile the floor", RoomWords.split("Bathroom, 8 by 10. New tub, tile the floor"))
        assertEquals("Basement bathroom" to "8 by 10, new tub", RoomWords.split("basement bathroom 8 by 10, new tub"))
        assertEquals("Kitchen" to "needs a new sink", RoomWords.split("the kitchen needs a new sink"))
        assertEquals("Bedroom 2" to "paint", RoomWords.split("Bedroom 2, paint"))
        assertEquals("Addition" to "frame two walls", RoomWords.split("Addition: frame two walls"))
        assertEquals("Laundry room" to "move the drain", RoomWords.split("In the laundry room move the drain"))
    }

    @Test
    fun neverLosesASizeOrACount() {
        assertEquals("Bedroom" to "2 windows, paint", RoomWords.split("Bedroom 2 windows, paint"))
        assertEquals("Bathroom" to "8x10 new tub", RoomWords.split("Bathroom 8x10 new tub"))
        assertEquals("Deck" to "12.5 by 16", RoomWords.split("Deck 12.5 by 16"))
    }

    @Test
    fun withNoRoomUpFrontEveryWordStays() {
        assertEquals("Job" to "Paint the kitchen and the hall", RoomWords.split("Paint the kitchen and the hall"))
        assertEquals("Job" to "Entrywaypost is rotted", RoomWords.split("Entrywaypost is rotted"))
        assertEquals("Kitchen" to "Kitchen", RoomWords.split("Kitchen"))
    }

    @Test
    fun theSameRoomAgainAddsToIt() {
        val sheet = WalkSheet().addSaid("Kitchen: new sink").addSaid("Hall, paint").addSaid("kitchen, two outlets").addSaid("  ")
        assertEquals(listOf("Kitchen" to "new sink\ntwo outlets", "Hall" to "paint"), sheet.rooms.map { it.name to it.notes })
        assertEquals(2, sheet.rooms.map { it.id }.toSet().size)
    }
}
