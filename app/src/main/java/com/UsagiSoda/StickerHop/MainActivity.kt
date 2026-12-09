package com.UsagiSoda.StickerHop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.UsagiSoda.StickerHop.ui.StickerCrateApp
import com.UsagiSoda.StickerHop.ui.theme.TelegramStickersTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TelegramStickersTheme {
                StickerCrateApp()
            }
        }
    }
}
