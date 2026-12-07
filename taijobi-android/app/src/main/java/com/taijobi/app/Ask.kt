package com.taijobi.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

data class Turn(val question: String, val answer: String, val from: String)

/**
 * What the model is told. Facts never come from the model: the dictionary entry
 * and the user's sentence go in, and the model is asked only to explain them.
 */
object Prompt {
    fun system(entry: Entry, sentence: String?, source: String?, short: Boolean): String = buildString {
        append("You help someone who is learning words. The dictionary entry below is the source of truth. ")
        append("Explain how the word works: its role in the sentence, grammar, nuance, register. ")
        append("Do not give your own pronunciation, readings, meanings, word splits or example sentences, ")
        append("and do not correct the dictionary. If the question needs a fact that the entry doesn't give, say so. ")
        append(if (short) "Answer in English in at most two sentences." else "Answer in English in a short paragraph.")
        append("\n\nDictionary entry (from the dictionary, not generated):\n")
        append(facts(entry))
        if (!sentence.isNullOrBlank()) {
            append("\n\nThe sentence it was found in")
            if (!source.isNullOrBlank()) append(" ($source)")
            append(":\n").append(sentence)
        }
    }

    fun facts(e: Entry): String = buildString {
        append(e.word)
        e.reading?.let { append(" ($it)") }
        for (b in e.blocks) {
            append("\n").append(b.dictionary)
            b.pos?.let { append(", ").append(it) }
            if (b.reading != null && b.reading != e.reading) append(", ").append(b.reading)
            append(":")
            b.meanings.take(8).forEachIndexed { i, m -> append("\n  ${i + 1}. ${m.text}") }
        }
        if (e.parts.size > 1) {
            append("\nParts: ").append(e.parts.joinToString(" + ") { if (it.link.isEmpty()) it.base else "${it.base}(+${it.link})" })
        }
    }

    fun question(entry: Entry, q: String?, hasSentence: Boolean) = q?.takeIf { it.isNotBlank() }
        ?: if (hasSentence) "What does ${entry.word} mean in this sentence?" else "How is ${entry.word} used?"
}

/** Ask settings, per device. */
object AskSettings {
    private fun p(c: Context) = c.getSharedPreferences("ask", Context.MODE_PRIVATE)
    fun macUrl(c: Context) = p(c).getString("mac", "")!!
    fun macModel(c: Context) = p(c).getString("model", "")!!
    fun phoneFirst(c: Context) = p(c).getBoolean("phoneFirst", false)
    fun set(c: Context, mac: String? = null, model: String? = null, phoneFirst: Boolean? = null) = p(c).edit().apply {
        mac?.let { putString("mac", it.trim().trimEnd('/')) }
        model?.let { putString("model", it) }
        phoneFirst?.let { putBoolean("phoneFirst", it) }
    }.apply()
}

/** Ollama on the Mac, over the LAN. */
object Ollama {
    /** "mac.local", "192.168.1.20:11434" or a full URL. */
    fun base(url: String) = when {
        "://" in url -> url
        ":" in url -> "http://$url"
        else -> "http://$url:11434"
    }

    /** Installed models, or null when the Mac can't be reached. */
    suspend fun models(url: String): List<String>? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        runCatching {
            val c = URL("${base(url)}/api/tags").openConnection() as HttpURLConnection
            c.connectTimeout = 2_000
            c.readTimeout = 3_000
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            o.optJSONArray("models").objects().map { it.getString("name") }
        }.getOrNull()
    }

    /** Streams the answer into [onText]. Throws when the Mac can't be reached. */
    suspend fun chat(url: String, model: String, system: String, history: List<Turn>, question: String, onText: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            for (t in history) {
                messages.put(JSONObject().put("role", "user").put("content", t.question))
                messages.put(JSONObject().put("role", "assistant").put("content", t.answer))
            }
            messages.put(JSONObject().put("role", "user").put("content", question))
            val body = JSONObject().put("model", model).put("messages", messages).put("stream", true).toString()
            val c = URL("${base(url)}/api/chat").openConnection() as HttpURLConnection
            c.connectTimeout = 3_000
            c.readTimeout = 120_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
            if (c.responseCode != 200) error("Ollama: ${c.responseCode} ${c.errorStream?.bufferedReader()?.readText().orEmpty().take(200)}")
            val sb = StringBuilder()
            c.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isBlank()) continue
                    val o = JSONObject(line)
                    o.optJSONObject("message")?.optString("content")?.let { sb.append(it); onText(sb.toString()) }
                    if (o.optBoolean("done")) break
                }
            }
            sb.toString()
        }
}

/** "Ask when the Mac is back": retried by WorkManager, answered with a notification. */
class AskLaterWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val url = AskSettings.macUrl(c)
        val model = AskSettings.macModel(c)
        if (Ollama.models(url) == null) return Result.retry()
        val word = inputData.getString("word")!!
        val question = inputData.getString("question")!!
        val answer = runCatching {
            Ollama.chat(url, model, inputData.getString("system")!!, emptyList(), question) {}
        }.getOrElse { return Result.retry() }
        AskLater.saveAnswer(c, inputData.getString("key")!!, Turn(question, answer, "mac"))
        notify(c, word, question, answer)
        return Result.success()
    }

    private fun notify(c: Context, word: String, question: String, answer: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ask", "Answers from your Mac", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 0,
            Intent(c, MainActivity::class.java).putExtra("word", word).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, "ask")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$word · $question")
            .setContentText(answer)
            .setStyle(NotificationCompat.BigTextStyle().bigText(answer))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(word.hashCode(), n) }
    }
}

object AskLater {
    fun key(word: String, sentence: String?) = "$word|${sentence.orEmpty()}"

    fun enqueue(c: Context, word: String, sentence: String?, system: String, question: String) {
        val req = OneTimeWorkRequestBuilder<AskLaterWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
            .setInputData(workDataOf("word" to word, "question" to question, "system" to system, "key" to key(word, sentence)))
            .build()
        WorkManager.getInstance(c).enqueue(req)
    }

    private fun p(c: Context) = c.getSharedPreferences("answers", Context.MODE_PRIVATE)

    fun saveAnswer(c: Context, key: String, t: Turn) {
        val list = JSONArray(p(c).getString(key, "[]"))
        list.put(JSONObject().put("q", t.question).put("a", t.answer).put("from", t.from))
        p(c).edit().putString(key, list.toString()).apply()
    }

    fun answers(c: Context, key: String): List<Turn> =
        JSONArray(p(c).getString(key, "[]")).objects().map { Turn(it.getString("q"), it.getString("a"), it.getString("from")) }
}
