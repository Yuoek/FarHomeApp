package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneCameraLensTest {
    @Test
    fun restoresSelectedPhoneLens() {
        assertEquals(PhoneCameraLens.FRONT, PhoneCameraLens.fromStorage("front"))
        assertEquals(PhoneCameraLens.BACK, PhoneCameraLens.fromStorage("back"))
    }

    @Test
    fun defaultsToBackLensForUnknownValue() {
        assertEquals(PhoneCameraLens.BACK, PhoneCameraLens.fromStorage("external"))
        assertEquals(PhoneCameraLens.BACK, PhoneCameraLens.fromStorage(null))
    }
}
