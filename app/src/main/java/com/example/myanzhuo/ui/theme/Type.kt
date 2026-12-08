package com.example.myanzhuo.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import com.example.myanzhuo.R
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalTextApi::class)
private fun bundledFamily(resource: Int) = FontFamily(
    listOf(400, 500, 600, 700, 800).map { weight ->
        Font(resource, weight = FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    }
)

private val Outfit = bundledFamily(R.font.outfit)
private val Manrope = bundledFamily(R.font.manrope)

val Typography = Typography(
    headlineSmall = TextStyle(fontFamily = Outfit, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold),
    titleMedium = TextStyle(fontFamily = Outfit, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
    titleSmall = TextStyle(fontFamily = Outfit, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = Manrope, fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = Manrope, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Manrope, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = Outfit, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold),
    labelMedium = TextStyle(fontFamily = Manrope, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
)
