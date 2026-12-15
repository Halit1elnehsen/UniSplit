package com.unisplit.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StaticAppInfoRepositoryTest {
    @Test
    fun suppliesTheApplicationName() {
        assertEquals("UniSplit", StaticAppInfoRepository().getAppInfo().name)
    }
}
