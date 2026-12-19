package app.orchard.tv.ui.study

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import app.orchard.tv.R
import app.orchard.tv.study.Study
import java.util.Locale

/**
 * Cabinet audio for the arcade game (fork addition): short synthesized effects through a
 * [SoundPool], a looping chiptune background through a [MediaPlayer] and English lines spoken by
 * the platform [TextToSpeech] engine. Every call is safe to make at any time: if a sound cannot
 * be loaded, the TTS engine is missing or a parent turned voice / effects off, the call quietly
 * does nothing.
 */
class ArcadeAudio(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private var bgm: MediaPlayer? = null
    private var bgmTried = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var released = false
    private val pendingSpeech = ArrayList<String>()

    init {
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val sp = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
            pool = sp
            ids["ready"] = sp.load(app, R.raw.arcade_ready, 1)
            ids["dice"] = sp.load(app, R.raw.arcade_dice, 1)
            ids["hop"] = sp.load(app, R.raw.arcade_hop, 1)
            ids["focus"] = sp.load(app, R.raw.arcade_focus, 1)
            ids["click"] = sp.load(app, R.raw.arcade_click, 1)
            ids["correct"] = sp.load(app, R.raw.arcade_correct, 1)
            ids["wrong"] = sp.load(app, R.raw.arcade_wrong, 1)
            ids["whoosh"] = sp.load(app, R.raw.arcade_whoosh, 1)
            ids["laser"] = sp.load(app, R.raw.arcade_laser, 1)
            ids["boom"] = sp.load(app, R.raw.arcade_boom, 1)
            ids["fanfare"] = sp.load(app, R.raw.arcade_fanfare, 1)
            ids["flip"] = sp.load(app, R.raw.arcade_flip, 1)
            ids["legend"] = sp.load(app, R.raw.arcade_legend, 1)
        }.onFailure { Log.w(TAG, "sound pool unavailable", it) }

        runCatching {
            tts = TextToSpeech(app) { status ->
                val engine = tts
                if (status == TextToSpeech.SUCCESS && engine != null) {
                    val lang = runCatching { engine.setLanguage(Locale.US) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                    ttsReady = lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED
                } else {
                    ttsReady = false
                }
                if (ttsReady) {
                    val queued = ArrayList(pendingSpeech)
                    pendingSpeech.clear()
                    for (line in queued) speakNow(line)
                } else {
                    pendingSpeech.clear()
                }
            }
        }.onFailure { Log.w(TAG, "tts unavailable", it) }
    }

    /** Plays a short cabinet effect by name ("ready", "dice", "hop", "focus", "click", ...). */
    fun sfx(name: String) {
        if (released || !Study.sfxOn) return
        val sp = pool ?: return
        val id = ids[name] ?: return
        if (id == 0) return
        val vol = if (name == "focus") 0.5f else 1f
        runCatching { sp.play(id, vol, vol, 1, 0, 1f) }
    }

    /**
     * Speaks one English line. Lines asked for before the engine finished starting are kept and
     * spoken once it is ready, so the opening line is not lost.
     */
    fun speak(text: String) {
        if (released || text.isBlank()) return
        main.post {
            if (released) return@post
            if (!Study.voiceEnglish) return@post
            if (ttsReady) {
                speakNow(text)
            } else if (tts != null) {
                if (pendingSpeech.size < 4) pendingSpeech.add(text)
            }
        }
    }

    private fun speakNow(text: String) {
        runCatching { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "arcade") }
    }

    /** Starts the looping background tune (no-op when effects are off or it is already playing). */
    fun bgmStart() {
        main.post {
            if (released || !Study.sfxOn) return@post
            runCatching {
                if (!bgmTried) {
                    bgmTried = true
                    bgm = MediaPlayer.create(app, R.raw.arcade_bgm)
                    bgm?.isLooping = true
                    bgm?.setVolume(0.2f, 0.2f)
                }
                val player = bgm ?: return@post
                if (!player.isPlaying) player.start()
            }.onFailure { Log.w(TAG, "bgm unavailable", it) }
        }
    }

    fun bgmStop() {
        main.post {
            runCatching { if (bgm?.isPlaying == true) bgm?.pause() }
        }
    }

    /** Stops everything; the instance must not be used afterwards. */
    fun release() {
        if (released) return
        released = true
        pendingSpeech.clear()
        runCatching { bgm?.stop() }
        runCatching { bgm?.release() }
        bgm = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        runCatching { pool?.release() }
        pool = null
    }

    companion object {
        private const val TAG = "ArcadeAudio"
    }
}