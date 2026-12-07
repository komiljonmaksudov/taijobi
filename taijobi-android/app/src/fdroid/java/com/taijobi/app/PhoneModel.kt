package com.taijobi.app

import android.content.Context
import java.io.File

/** The F-Droid build has no on-phone model: LiteRT-LM ships prebuilt native code. Ask uses the Mac only. */
object PhoneModel {
    const val NAME = "Gemma 4 E2B"
    const val SUPPORTED = false

    fun file(c: Context) = File(c.getExternalFilesDir("models"), "model.litertlm")
    fun available(c: Context) = false

    suspend fun answer(c: Context, system: String, history: List<Turn>, question: String, onText: (String) -> Unit): String =
        error("no phone model in this build")
}
