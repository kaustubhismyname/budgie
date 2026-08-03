package com.kaustubh.budgie.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.test.assertFails

class LimitedInputTest {
    @Test fun readsThroughLimitAndRejectsOneByteOver() {
        assertArrayEquals(byteArrayOf(1, 2, 3), ByteArrayInputStream(byteArrayOf(1, 2, 3)).readLimited(3))
        assertFails { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)).readLimited(3) }
    }
}
