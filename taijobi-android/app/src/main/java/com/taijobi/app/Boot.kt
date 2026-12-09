package com.taijobi.app

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Loads the dictionaries and the word list once per process; both activities wait on [ready]. */
object Boot {
    var ready by mutableStateOf(false)
        private set
    val canRead get() = Environment.isExternalStorageManager()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false
    private var pending: Job? = null

    fun start(c: Context) {
        if (!canRead) return
        val app = c.applicationContext
        if (started) { refresh(app); return }
        started = true
        WordList.init(app)
        scope.launch {
            Dictionaries.reload(app)
            // A dictionary format change (v4 added pronunciation and gender): fetch the new files.
            DictScan.outdated(Downloads.dir(app)).takeIf { it.isNotEmpty() }?.let { Downloads.start(app, it) }
            WordList.reload()
            WordList.watch { pending?.cancel(); pending = scope.launch { delay(300); WordList.reload() } }
            ready = true
        }
    }

    /** Back in the app: Eigenheim may have brought new or changed files. */
    fun refresh(c: Context) {
        scope.launch { Dictionaries.reload(c.applicationContext); WordList.reload() }
    }
}
