package com.example.argames.ui.menu

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Общий тёмный фон для всех экранов меню. */
val MenuBackground = Brush.verticalGradient(listOf(Color(0xFF0D1B2A), Color(0xFF1B3A57)))

@Composable
fun MainMenuScreen(
    onPlayBot: () -> Unit,
    onAccount: () -> Unit
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MenuBackground)
            .systemBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "AR Chess",
                fontSize = 42.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = "Шахматы в дополненной реальности",
                color = Color(0xFFB0BEC5),
                modifier = Modifier.padding(top = 8.dp, bottom = 48.dp)
            )

            MenuButton("Играть против бота", onPlayBot)
            Spacer(Modifier.height(16.dp))
            MenuButton("Против игрока (скоро)") {
                Toast.makeText(context, "Этот режим появится позже", Toast.LENGTH_SHORT).show()
            }
            Spacer(Modifier.height(16.dp))
            MenuButton("Аккаунт", onAccount)
        }
    }
}

@Composable
private fun MenuButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Text(text, fontSize = 18.sp)
    }
}