package com.example.argames.ui.menu

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.argames.game.Difficulty
import com.example.argames.game.PlayerColor

@Composable
fun DifficultyScreen(
    onBack: () -> Unit,
    onStart: (Difficulty, PlayerColor) -> Unit
) {
    var difficulty by remember { mutableStateOf(Difficulty.EASY) }
    var color by remember { mutableStateOf(PlayerColor.WHITE) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MenuBackground)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        TextButton(onClick = onBack) {
            Text("← Назад", color = Color.White, fontSize = 16.sp)
        }

        Text(
            "Сложность бота",
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = 12.dp)
        )

        Difficulty.entries.forEach { level ->
            val selected = level == difficulty
            Card(
                onClick = { difficulty = level },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) Color(0xFF1E5F8C) else Color(0xFF22344A)
                ),
                border = if (selected) BorderStroke(2.dp, Color(0xFF4FC3F7)) else null
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(level.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(level.description, color = Color(0xFFB0BEC5), fontSize = 14.sp)
                }
            }
        }

        Text(
            "Ваш цвет",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PlayerColor.entries.forEach { option ->
                FilterChip(
                    selected = option == color,
                    onClick = { color = option },
                    label = { Text(option.title) }
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onStart(difficulty, color) },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("Начать игру", fontSize = 18.sp)
        }
    }
}