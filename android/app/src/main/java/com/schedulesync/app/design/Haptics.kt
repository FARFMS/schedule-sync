package com.schedulesync.app.design

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/** spec 5.3-4：全局震动，类 iPhone 按键质感，四级。 */
enum class HapticLevel { LIGHT, MEDIUM, SUCCESS, WARNING }

class Haptics(private val view: View) {
    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val mgr = view.context.getSystemService(VibratorManager::class.java)
            mgr.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            view.context.getSystemService(Vibrator::class.java)
        }
    }

    fun fire(level: HapticLevel) {
        // 优先走系统 performHapticFeedback（省权限、跟系统触感强度设置）；强度不够再落 vibrator
        val sys = when (level) {
            HapticLevel.LIGHT -> HapticFeedbackConstants.CLOCK_TICK
            HapticLevel.MEDIUM -> HapticFeedbackConstants.KEYBOARD_TAP
            HapticLevel.SUCCESS -> HapticFeedbackConstants.CONFIRM
            HapticLevel.WARNING -> HapticFeedbackConstants.REJECT
        }
        val ok = view.performHapticFeedback(sys)
        if (!ok) vibrate(patternFor(level))
    }

    private fun vibrate(pattern: LongArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    companion object {
        /** 四级互异的毫秒波形（测试钉互异性）。 */
        fun patternFor(level: HapticLevel): LongArray = when (level) {
            HapticLevel.LIGHT -> longArrayOf(0, 8)
            HapticLevel.MEDIUM -> longArrayOf(0, 16)
            HapticLevel.SUCCESS -> longArrayOf(0, 10, 60, 14)
            HapticLevel.WARNING -> longArrayOf(0, 30, 80, 30)
        }
    }
}
