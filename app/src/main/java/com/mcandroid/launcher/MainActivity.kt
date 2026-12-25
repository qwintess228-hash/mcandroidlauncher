package com.mcandroid.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.mcandroid.launcher.ui.game.GameScreen
import com.mcandroid.launcher.ui.home.HomeScreen
import com.mcandroid.launcher.ui.theme.McLauncherTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            McLauncherTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    LauncherNavHost()
                }
            }
        }
    }
}

/**
 * Минимальная навигация: главный экран -> игровой экран.
 * Переход возможен, когда задан никнейм (оффлайн-профиль).
 */
@Composable
private fun LauncherNavHost() {
    var inGame by rememberSaveable { mutableStateOf(false) }
    var gameNickname by rememberSaveable { mutableStateOf("") }

    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("mcandroid", android.content.Context.MODE_PRIVATE)
    }

    if (inGame) {
        GameScreen(
            nickname = gameNickname,
            onExit = { inGame = false }
        )
    } else {
        HomeScreen(
            onLaunchGame = {
                val nickname = prefs.getString("nickname", "").orEmpty().trim()
                if (nickname.isNotBlank()) {
                    gameNickname = nickname
                    inGame = true
                }
            }
        )
    }
}
