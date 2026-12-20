@file:Suppress("MagicNumber", "MaxLineLength", "TooManyFunctions")

package com.unisplit.presentation.uifidelity.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Exact stroke-based 24x24 vector icons converted from the approved HTML prototype SVG_ICONS
 * and bottom navigation paths.
 */
object UniSplitIcons {
    private fun strokeIcon(
        name: String,
        strokeWidth: Float = 1.9f,
        autoMirror: Boolean = false,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }.build()

    val Home: ImageVector by lazy {
        strokeIcon("Home") {
            moveTo(3f, 10.5f)
            lineTo(12f, 3f)
            lineTo(21f, 10.5f)
            verticalLineTo(20f)
            curveTo(21f, 20.55f, 20.55f, 21f, 20f, 21f)
            horizontalLineTo(15f)
            verticalLineTo(15f)
            horizontalLineTo(9f)
            verticalLineTo(21f)
            horizontalLineTo(4f)
            curveTo(3.45f, 21f, 3f, 20.55f, 3f, 20f)
            close()
        }
    }

    val Expenses: ImageVector by lazy {
        strokeIcon("Expenses") {
            moveTo(9f, 5f)
            horizontalLineTo(7f)
            curveTo(5.9f, 5f, 5f, 5.9f, 5f, 7f)
            verticalLineTo(19f)
            curveTo(5f, 20.1f, 5.9f, 21f, 7f, 21f)
            horizontalLineTo(17f)
            curveTo(18.1f, 21f, 19f, 20.1f, 19f, 19f)
            verticalLineTo(7f)
            curveTo(19f, 5.9f, 18.1f, 5f, 17f, 5f)
            horizontalLineTo(15f)
            moveTo(9f, 5f)
            curveTo(9f, 6.1f, 9.9f, 7f, 11f, 7f)
            horizontalLineTo(13f)
            curveTo(14.1f, 7f, 15f, 6.1f, 15f, 5f)
            moveTo(9f, 14f)
            horizontalLineTo(15f)
            moveTo(9f, 18f)
            horizontalLineTo(13f)
        }
    }

    val Debts: ImageVector by lazy {
        strokeIcon("Debts") {
            moveTo(12f, 3f)
            verticalLineTo(21f)
            moveTo(5f, 12f)
            horizontalLineTo(19f)
            moveTo(5f, 12f)
            lineTo(8f, 9f)
            moveTo(5f, 12f)
            lineTo(8f, 15f)
            moveTo(19f, 12f)
            lineTo(16f, 9f)
            moveTo(19f, 12f)
            lineTo(16f, 15f)
        }
    }

    val Reports: ImageVector by lazy {
        strokeIcon("Reports") {
            moveTo(18f, 20f)
            verticalLineTo(10f)
            moveTo(12f, 20f)
            verticalLineTo(4f)
            moveTo(6f, 20f)
            verticalLineTo(14f)
        }
    }

    val Profile: ImageVector by lazy {
        strokeIcon("Profile") {
            moveTo(20f, 21f)
            verticalLineTo(19f)
            curveTo(20f, 16.79f, 18.21f, 15f, 16f, 15f)
            horizontalLineTo(8f)
            curveTo(5.79f, 15f, 4f, 16.79f, 4f, 19f)
            verticalLineTo(21f)
            moveTo(16f, 7f)
            arcTo(4f, 4f, 0f, true, true, 8f, 7f)
            arcTo(4f, 4f, 0f, true, true, 16f, 7f)
        }
    }

    val Bell: ImageVector by lazy {
        strokeIcon("Bell") {
            moveTo(18f, 8f)
            curveTo(18f, 4.69f, 15.31f, 2f, 12f, 2f)
            curveTo(8.69f, 2f, 6f, 4.69f, 6f, 8f)
            curveTo(6f, 15f, 3f, 17f, 3f, 17f)
            horizontalLineTo(21f)
            curveTo(21f, 17f, 18f, 15f, 18f, 8f)
            moveTo(13.73f, 21f)
            curveTo(13.38f, 21.6f, 12.73f, 22f, 12f, 22f)
            curveTo(11.27f, 22f, 10.62f, 21.6f, 10.27f, 21f)
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus", strokeWidth = 2.4f) {
            moveTo(12f, 5f)
            verticalLineTo(19f)
            moveTo(5f, 12f)
            horizontalLineTo(19f)
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            moveTo(18f, 6f)
            lineTo(6f, 18f)
            moveTo(6f, 6f)
            lineTo(18f, 18f)
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check", strokeWidth = 2.2f) {
            moveTo(20f, 6f)
            lineTo(9f, 17f)
            lineTo(4f, 12f)
        }
    }

    val CheckCircle: ImageVector by lazy {
        strokeIcon("CheckCircle") {
            moveTo(22f, 11.08f)
            verticalLineTo(12f)
            arcTo(10f, 10f, 0f, true, true, 16.07f, 2.86f)
            moveTo(22f, 4f)
            lineTo(12f, 14.01f)
            lineTo(9f, 11.01f)
        }
    }

    val ArrowLeft: ImageVector by lazy {
        strokeIcon("ArrowLeft", autoMirror = true) {
            moveTo(19f, 12f)
            horizontalLineTo(5f)
            moveTo(12f, 19f)
            lineTo(5f, 12f)
            lineTo(12f, 5f)
        }
    }

    val ArrowRight: ImageVector by lazy {
        strokeIcon("ArrowRight", autoMirror = true) {
            moveTo(5f, 12f)
            horizontalLineTo(19f)
            moveTo(12f, 5f)
            lineTo(19f, 12f)
            lineTo(12f, 19f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight", autoMirror = true) {
            moveTo(9f, 18f)
            lineTo(15f, 12f)
            lineTo(9f, 6f)
        }
    }

    val ChevronDown: ImageVector by lazy {
        strokeIcon("ChevronDown") {
            moveTo(6f, 9f)
            lineTo(12f, 15f)
            lineTo(18f, 9f)
        }
    }

    val Lock: ImageVector by lazy {
        strokeIcon("Lock") {
            moveTo(5f, 11f)
            horizontalLineTo(19f)
            curveTo(20.1f, 11f, 21f, 11.9f, 21f, 13f)
            verticalLineTo(20f)
            curveTo(21f, 21.1f, 20.1f, 22f, 19f, 22f)
            horizontalLineTo(5f)
            curveTo(3.9f, 22f, 3f, 21.1f, 3f, 20f)
            verticalLineTo(13f)
            curveTo(3f, 11.9f, 3.9f, 11f, 5f, 11f)
            moveTo(7f, 11f)
            verticalLineTo(7f)
            arcTo(5f, 5f, 0f, false, true, 17f, 7f)
            verticalLineTo(11f)
        }
    }

    val Clock: ImageVector by lazy {
        strokeIcon("Clock") {
            moveTo(22f, 12f)
            arcTo(10f, 10f, 0f, true, true, 2f, 12f)
            arcTo(10f, 10f, 0f, true, true, 22f, 12f)
            moveTo(12f, 6f)
            verticalLineTo(12f)
            lineTo(16f, 14f)
        }
    }

    val Info: ImageVector by lazy {
        strokeIcon("Info") {
            moveTo(22f, 12f)
            arcTo(10f, 10f, 0f, true, true, 2f, 12f)
            arcTo(10f, 10f, 0f, true, true, 22f, 12f)
            moveTo(12f, 16f)
            verticalLineTo(12f)
            moveTo(12f, 8f)
            horizontalLineTo(12.01f)
        }
    }

    val Edit: ImageVector by lazy {
        strokeIcon("Edit") {
            moveTo(11f, 4f)
            horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f)
            verticalLineTo(20f)
            curveTo(2f, 21.1f, 2.9f, 22f, 4f, 22f)
            horizontalLineTo(18f)
            curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f)
            verticalLineTo(13f)
            moveTo(18.5f, 2.5f)
            curveTo(19.33f, 1.67f, 20.67f, 1.67f, 21.5f, 2.5f)
            curveTo(22.33f, 3.33f, 22.33f, 4.67f, 21.5f, 5.5f)
            lineTo(12f, 15f)
            lineTo(8f, 16f)
            lineTo(9f, 12f)
            close()
        }
    }

    val Receipt: ImageVector by lazy {
        strokeIcon("Receipt") {
            moveTo(4f, 2f)
            verticalLineTo(22f)
            lineTo(7f, 20f)
            lineTo(10f, 22f)
            lineTo(12f, 20f)
            lineTo(14f, 22f)
            lineTo(17f, 20f)
            lineTo(20f, 22f)
            verticalLineTo(2f)
            lineTo(17f, 4f)
            lineTo(14f, 2f)
            lineTo(12f, 4f)
            lineTo(10f, 2f)
            lineTo(7f, 4f)
            close()
            moveTo(8f, 9f)
            horizontalLineTo(16f)
            moveTo(8f, 13f)
            horizontalLineTo(14f)
        }
    }

    val Leaf: ImageVector by lazy {
        strokeIcon("Leaf") {
            moveTo(11f, 20f)
            curveTo(7.13f, 20f, 4f, 16.87f, 4f, 13f)
            curveTo(4f, 7f, 10f, 3f, 20f, 3f)
            curveTo(20f, 13f, 16f, 20f, 11f, 20f)
            moveTo(4f, 20f)
            curveTo(7f, 17f, 10f, 14f, 15f, 11f)
        }
    }

    val Alert: ImageVector by lazy {
        strokeIcon("Alert") {
            moveTo(10.29f, 3.86f)
            lineTo(1.82f, 18f)
            curveTo(1.1f, 19.2f, 1.96f, 20.72f, 3.53f, 20.72f)
            horizontalLineTo(20.47f)
            curveTo(22.04f, 20.72f, 22.9f, 19.2f, 22.18f, 18f)
            lineTo(13.71f, 3.86f)
            curveTo(12.93f, 2.55f, 11.07f, 2.55f, 10.29f, 3.86f)
            moveTo(12f, 9f)
            verticalLineTo(13f)
            moveTo(12f, 17f)
            horizontalLineTo(12.01f)
        }
    }

    val WifiOff: ImageVector by lazy {
        strokeIcon("WifiOff") {
            moveTo(1f, 1f)
            lineTo(23f, 23f)
            moveTo(16.72f, 11.06f)
            curveTo(17.54f, 11.46f, 18.31f, 11.96f, 19f, 12.55f)
            moveTo(5f, 12.55f)
            curveTo(6.48f, 11.31f, 8.26f, 10.48f, 10.17f, 10.16f)
            moveTo(8.53f, 16.11f)
            curveTo(10.52f, 14.56f, 13.48f, 14.56f, 15.47f, 16.11f)
            moveTo(12f, 20f)
            horizontalLineTo(12.01f)
        }
    }

    val Inbox: ImageVector by lazy {
        strokeIcon("Inbox") {
            moveTo(22f, 12f)
            horizontalLineTo(16f)
            lineTo(14f, 15f)
            horizontalLineTo(10f)
            lineTo(8f, 12f)
            horizontalLineTo(2f)
            moveTo(5.45f, 5.11f)
            lineTo(2f, 12f)
            verticalLineTo(18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
            horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            verticalLineTo(12f)
            lineTo(18.55f, 5.11f)
            curveTo(18.21f, 4.43f, 17.52f, 4f, 16.76f, 4f)
            horizontalLineTo(7.24f)
            curveTo(6.48f, 4f, 5.79f, 4.43f, 5.45f, 5.11f)
            close()
        }
    }

    val Sun: ImageVector by lazy {
        strokeIcon("Sun") {
            moveTo(16f, 12f)
            arcTo(4f, 4f, 0f, true, true, 8f, 12f)
            arcTo(4f, 4f, 0f, true, true, 16f, 12f)
            moveTo(12f, 2f)
            verticalLineTo(4f)
            moveTo(12f, 20f)
            verticalLineTo(22f)
            moveTo(4.93f, 4.93f)
            lineTo(6.34f, 6.34f)
            moveTo(17.66f, 17.66f)
            lineTo(19.07f, 19.07f)
            moveTo(2f, 12f)
            horizontalLineTo(4f)
            moveTo(20f, 12f)
            horizontalLineTo(22f)
            moveTo(6.34f, 17.66f)
            lineTo(4.93f, 19.07f)
            moveTo(19.07f, 4.93f)
            lineTo(17.66f, 6.34f)
        }
    }

    val Moon: ImageVector by lazy {
        strokeIcon("Moon") {
            moveTo(21f, 12.79f)
            arcTo(9f, 9f, 0f, true, true, 11.21f, 3f)
            arcTo(7f, 7f, 0f, false, false, 21f, 12.79f)
            close()
        }
    }

    val Ban: ImageVector by lazy {
        strokeIcon("Ban") {
            moveTo(22f, 12f)
            arcTo(10f, 10f, 0f, true, true, 2f, 12f)
            arcTo(10f, 10f, 0f, true, true, 22f, 12f)
            moveTo(4.93f, 4.93f)
            lineTo(19.07f, 19.07f)
        }
    }
}
