package com.unisplit.presentation.auth

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import org.junit.Assert.assertEquals
import org.junit.Test

class AuthCursorBrushTest {
    @Test
    fun `normal fields and visible passwords use the theme cursor`() {
        val cursorColor = Color(0xFFE89B4F)

        assertEquals(
            SolidColor(cursorColor),
            authCursorBrush(
                isPassword = false,
                hasText = true,
                passwordVisible = false,
                passwordSuccess = false,
                cursorColor = cursorColor
            )
        )
        assertEquals(
            SolidColor(cursorColor),
            authCursorBrush(
                isPassword = true,
                hasText = true,
                passwordVisible = true,
                passwordSuccess = false,
                cursorColor = cursorColor
            )
        )
        assertEquals(
            SolidColor(cursorColor),
            authCursorBrush(
                isPassword = true,
                hasText = false,
                passwordVisible = false,
                passwordSuccess = false,
                cursorColor = cursorColor
            )
        )
    }

    @Test
    fun `masked password balls and confirmed success hide the text cursor`() {
        val cursorColor = Color(0xFFE89B4F)

        assertEquals(
            SolidColor(Color.Transparent),
            authCursorBrush(
                isPassword = true,
                hasText = true,
                passwordVisible = false,
                passwordSuccess = false,
                cursorColor = cursorColor
            )
        )
        assertEquals(
            SolidColor(Color.Transparent),
            authCursorBrush(
                isPassword = true,
                hasText = true,
                passwordVisible = true,
                passwordSuccess = true,
                cursorColor = cursorColor
            )
        )
    }
}
