package com.gym.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Easter egg when you start a workout together: the "Sixty nine" logo over the whole screen for a moment, with "nine" turning
 * upside down into its place above the x. A tap closes it sooner.
 */
@Composable
fun SixtyNineSplash(onDone: () -> Unit) {
    val shown = remember { Animatable(0f) }
    val turn = remember { Animatable(-180f) }
    LaunchedEffect(Unit) {
        launch { delay(250); turn.animateTo(0f, tween(800, easing = FastOutSlowInEasing)) }
        shown.animateTo(1f, tween(200))
        delay(2_000)
        shown.animateTo(0f, tween(250))
        onDone()
    }
    val word = remember { logoPath(WORD) }
    val x = remember { logoPath(X) }
    val nine = remember { logoPath(NINE) }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.background(Color(0xFF111317))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.widthIn(max = 420.dp).fillMaxWidth(0.8f).aspectRatio(WIDTH / HEIGHT).semantics { contentDescription = "Sixty nine" }) {
            scale(size.width / WIDTH, pivot = Offset.Zero) {
                drawPath(word, Color(0xFFF5F1EA))
                drawPath(x, Color(0xFFFF7A45))
                rotate(turn.value, pivot = NINE_CENTRE) { drawPath(nine, Color(0xFF3CC8B4)) }
            }
        }
    }
}

private fun logoPath(data: String): Path = PathParser().parsePathString(data).toPath().apply { fillType = PathFillType.EvenOdd }

// The logo's outlines (traced from the design), so it looks the same on both phones without its font.
private const val WIDTH = 2248f
private const val HEIGHT = 854f
private val NINE_CENTRE = Offset(1075.5f, 90.5f)
private const val WORD =
        "M554,42 572,27 586,20 602,16 618,14 646,14 666,17 682,22 700,33 712,46 719,58 723,74 724,90 722,106 718,118 711,130 698,143 " +
        "686,151 664,158 632,161 614,160 592,156 576,150 560,139 552,130 545,116 542,106 542,70 546,56Z  M47,134 66,114 84,101 100,91 " +
        "132,76 170,65 198,60 232,57 268,57 302,60 326,64 354,71 384,82 410,96 432,111 460,138 468,148 487,180 496,208 500,238 500,268 " +
        "498,277 358,300 357,278 352,250 348,238 336,218 322,203 310,194 294,187 270,181 220,181 200,186 188,191 176,199 166,208 159,222 " +
        "156,236 157,250 165,266 174,275 188,285 216,297 326,329 372,344 402,356 428,369 454,385 470,398 494,426 508,448 519,482 523,512 " +
        "523,542 521,560 515,586 500,618 483,642 462,662 438,678 418,689 380,703 356,709 326,714 292,717 222,716 190,712 160,706 114,690 " +
        "92,678 70,663 56,651 38,632 27,616 17,596 7,568 0,526 0,498 2,497 144,466 147,496 152,516 161,536 175,554 192,569 210,579 226,585 " +
        "252,590 294,590 312,587 334,580 352,570 365,556 371,542 372,534 371,522 368,514 361,502 354,494 338,483 306,469 194,436 132,414 " +
        "96,397 76,385 58,371 39,350 22,324 13,302 7,266 7,234 11,206 19,180 31,156Z  M1552,81 1642,82 1642,197 1758,198 1758,322 1642,322 " +
        "1642,526 1646,546 1652,558 1662,568 1674,576 1692,581 1714,581 1730,578 1758,568 1758,702 1752,704 1728,710 1700,714 1642,715 " +
        "1608,710 1584,703 1564,694 1546,683 1526,664 1514,646 1499,612 1491,576 1488,534 1488,318 1433,318 1433,220 1452,218 1484,208 " +
        "1504,196 1517,184 1529,168 1537,150 1546,120Z  M556,197 710,198 710,704 555,704Z  M1790,197 1944,198 1944,382 1946,416 1952,454 " +
        "1960,478 1971,498 1986,511 1998,517 2012,519 2032,517 2046,512 2056,505 2071,486 2083,458 2090,424 2094,382 2094,198 2248,198 " +
        "2248,582 2246,606 2238,652 2227,690 2218,712 2195,752 2171,782 2154,797 2140,808 2116,823 2080,839 2046,848 2008,853 1950,853 " +
        "1900,847 1864,839 1812,822 1781,806 1814,660 1818,651 1830,663 1854,679 1878,691 1908,701 1934,707 1960,710 1982,710 2016,705 " +
        "2032,700 2054,689 2072,675 2085,660 2094,646 2105,620 2111,594 2114,570 2114,460 2106,460 2101,512 2095,540 2086,566 2076,586 " +
        "2063,604 2050,619 2030,634 2008,644 1982,651 1966,653 1930,652 1906,647 1886,640 1864,627 1845,610 1825,582 1811,552 1803,526 " +
        "1794,480 1790,432Z"
private const val X =
        "M758,197 992,197 1090,361 1094,361 1098,356 1188,197 1420,197 1223,450 1423,704 1186,704 1097,548 1094,543 1090,543 988,704 " +
        "756,704 757,702 962,450 959,444Z"
private const val NINE =
        "M848,18 854,12 866,5 880,1 900,0 926,5 938,12 947,20 952,26 960,46 962,70 958,92 953,104 947,114 938,123 920,132 894,135 874,131 " +
        "860,123 853,116 846,106 841,90 840,64 842,60 922,59 923,56 922,50 917,40 912,34 902,30 890,30 884,32 877,38 874,50 840,46 840,34Z " +
        "M980,4 1019,4 1019,80 1024,94 1034,101 1042,101 1048,98 1055,92 1060,80 1063,62 1063,4 1102,4 1102,131 1069,130 1068,86 1066,88 " +
        "1064,102 1058,116 1046,129 1040,132 1026,135 1012,134 1000,129 991,122 983,106 979,84Z  M1128,4 1166,4 1166,131 1127,130Z  M1190,4 " +
        "1229,4 1229,80 1234,94 1238,99 1244,101 1252,101 1258,98 1266,90 1270,80 1272,70 1272,6 1274,4 1312,4 1312,131 1279,130 1278,86 " +
        "1276,88 1274,100 1269,114 1258,128 1250,132 1236,135 1222,134 1212,131 1200,120 1192,104 1189,86Z  M876,82 878,90 882,98 890,103 " +
        "896,104 906,103 912,100 919,92 922,84 922,81Z  M1125,152 1130,147 1138,144 1158,145 1162,147 1169,154 1169,170 1162,178 1156,180 " +
        "1142,181 1134,179 1126,174 1123,166 1123,158Z"
