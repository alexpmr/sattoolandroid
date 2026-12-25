package com.pt2vhf.sattool.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.ui.components.versionWithDate
import com.pt2vhf.sattool.ui.theme.Night
import kotlinx.coroutines.delay

const val WEBSITE_URL = "https://www.pt2vhf.com"
const val WEBSITE_LABEL = "www.PT2VHF.com"

/** Branded splash shown on cold start; tap to skip. */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(2200)
        onFinished()
    }
    Box(Modifier.fillMaxSize().background(Night).clickable(onClick = onFinished)) {
        // Fit: the whole artwork is always visible, letterboxed on the night-sky colour.
        Image(
            painterResource(R.drawable.splash),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().systemBarsPadding().padding(bottom = 64.dp),
        )
        Text(
            versionWithDate("v", 11.sp),
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 72.dp),
        )
        Text(
            WEBSITE_LABEL,
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp)
                .background(Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(50))
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}
