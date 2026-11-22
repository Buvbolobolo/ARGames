package com.example.argames.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AccountScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MenuBackground)
            .systemBarsPadding()
            .padding(20.dp)
    ) {
        TextButton(onClick = onBack) {
            Text("← Назад", color = Color.White, fontSize = 16.sp)
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .background(Color(0xFF1E5F8C), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("♟", fontSize = 48.sp, color = Color.White)
            }
            Text(
                "Игрок",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 16.dp)
            )
            Text("Уровень 1", color = Color(0xFFB0BEC5), modifier = Modifier.padding(top = 4.dp))
            Text(
                "Достижения и статистика появятся позже",
                color = Color(0xFF78909C),
                modifier = Modifier.padding(top = 24.dp)
            )
        }
    }
}