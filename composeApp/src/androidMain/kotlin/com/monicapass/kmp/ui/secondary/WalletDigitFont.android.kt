package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.Font
import com.monicapass.kmp.R

@OptIn(ExperimentalTextApi::class)
internal actual fun walletDigitFont(settings: FontVariation.Settings): FontFamily =
    FontFamily(Font(R.font.google_sans_flex_card, variationSettings = settings))
