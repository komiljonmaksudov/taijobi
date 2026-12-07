package com.taijobi.app

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Gemma 4 E2B on the phone through LiteRT-LM. The model file is the user's, in app storage. */
object PhoneModel {
    const val NAME = "Gemma 4 E2B"
    const val SUPPORTED = true

    fun file(c: Context) = File(c.getExternalFilesDir("models"), "model.litertlm")
    fun available(c: Context) = file(c).length() > 0

    private var engine: Engine? = null

    suspend fun answer(c: Context, system: String, history: List<Turn>, question: String, onText: (String) -> Unit): String =
        withContext(Dispatchers.Default) {
            val e = engine ?: Engine(EngineConfig(file(c).path, Backend.CPU(), cacheDir = c.cacheDir.path))
                .also { it.initialize(); engine = it }
            val prompt = buildString {
                for (t in history) append("Q: ${t.question}\nA: ${t.answer}\n\n")
                append(question)
            }
            e.createConversation(ConversationConfig(systemInstruction = Contents.of(system))).use { conv ->
                suspendCancellableCoroutine { cont ->
                    val sb = StringBuilder()
                    conv.sendMessageAsync(prompt, object : MessageCallback {
                        override fun onMessage(message: Message) {
                            sb.append(message.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text })
                            onText(sb.toString())
                        }
                        override fun onDone() = cont.resume(sb.toString())
                        override fun onError(throwable: Throwable) = cont.resumeWithException(throwable)
                    })
                }
            }
        }
}
