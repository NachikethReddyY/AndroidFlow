package app.androidflow

import android.app.Application
import android.content.ComponentCallbacks2
import app.androidflow.core.HistoryStore
import app.androidflow.core.SettingsStore
import app.androidflow.core.VocabularyStore
import app.androidflow.engine.EngineHub
import app.androidflow.engine.ModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers

/** Application-wide singletons. Reach them with `AppGraph.get()` or `(context.applicationContext as AppGraph)`. */
class AppGraph : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { SettingsStore(filesDir.resolve("settings")) }
    val history by lazy { HistoryStore(filesDir.resolve("history")) }
    val vocabulary by lazy { VocabularyStore(filesDir.resolve("vocabulary")) }
    val models by lazy { ModelManager(this) }
    val engine by lazy { EngineHub(this) }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) engine.releaseTextModels()
    }

    companion object {
        lateinit var instance: AppGraph
            private set
        fun get(): AppGraph = instance
    }
}
