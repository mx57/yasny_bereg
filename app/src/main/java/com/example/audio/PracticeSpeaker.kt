package com.example.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/**
 * Аудио-сопровождение практик (аудит, этап 2): системный синтез речи.
 *
 * Сознательно без сетевых TTS-сервисов: тексты произносятся движком,
 * установленным на устройстве, офлайн. Если движка нет — hasEngine = false,
 * и кнопка «Слушать» не показывается.
 */
class PracticeSpeaker(context: Context) {
    var hasEngine: Boolean = false
        private set

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            hasEngine = status == TextToSpeech.SUCCESS &&
                runCatching { tts?.language = Locale("ru") }.isSuccess
        }
    }

    fun speak(text: String) {
        val engine = tts ?: return
        engine.stop()
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "yasny_practice")
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}

/** Композабл-обёртка: один экземпляр TTS на экран, освобождение при уходе. */
@Composable
fun rememberPracticeSpeaker(): PracticeSpeaker {
    val context = LocalContext.current
    val speaker = remember { PracticeSpeaker(context) }
    DisposableEffect(Unit) {
        onDispose { speaker.shutdown() }
    }
    return speaker
}
