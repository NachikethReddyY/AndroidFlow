package app.androidflow.service

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import app.androidflow.AppGraph

object Haptics {
    fun tick(context: Context, strong: Boolean = false) {
        if (!AppGraph.get().settings.settings.value.haptics) return
        val v = context.getSystemService(Vibrator::class.java) ?: return
        runCatching {
            v.vibrate(VibrationEffect.createPredefined(if (strong) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_TICK))
        }
    }
}
