package com.schedulesync.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.MainScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // P5 收敛：hapticSinkDefaulted() 虚构调用不存在——haptics 在 MainScreen 组合期接线（LocalView + Haptics）
        setContent {
            ScheduleSyncTheme {
                MainScreen(AppState())
            }
        }
    }
}
