package app.orchard.tv.ui.study

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.orchard.tv.R
import app.orchard.tv.study.Study
import kotlin.math.max

/**
 * Cabinet audio for the arcade games (fork addition): short synthesized effects and the bundled
 * English announcer clips through a [SoundPool], plus a looping chiptune background through a
 * [MediaPlayer]. Voice lines are pre-recorded OGG clips shipped in res/raw (vo_<game>_<key>.ogg)
 * so playback is instant and does not depend on the TV's TextToSpeech engine. Every call is safe
 * to make at any time: if a sound cannot be loaded or a parent turned voice / effects off, the
 * call quietly does nothing.
 */
class ArcadeAudio(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private var bgm: MediaPlayer? = null
    private var bgmTried = false
    private var released = false
    private var voiceStream = 0
    private var correctStreak = 0
    private var seqPlayer: MediaPlayer? = null
    private var seqToken = 0
    @Volatile
    private var seqPlaying = false
    private val duckRestore = Runnable {
        runCatching { bgm?.setVolume(BGM_BASE, BGM_BASE) }
    }

    init {
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val sp = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(attrs).build()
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
            ids["shuffle"] = sp.load(app, R.raw.arcade_shuffle, 1)
            ids["hatch"] = sp.load(app, R.raw.arcade_hatch, 1)
            ids["munch"] = sp.load(app, R.raw.arcade_munch, 1)
            ids["crack"] = sp.load(app, R.raw.arcade_crack, 1)
            // Bundled English announcer clips.
            ids["vo_pet_welcome"] = sp.load(app, R.raw.vo_pet_welcome, 1)
            ids["vo_pet_hatch"] = sp.load(app, R.raw.vo_pet_hatch, 1)
            ids["vo_pet_grow"] = sp.load(app, R.raw.vo_pet_grow, 1)
            ids["vo_pet_correct"] = sp.load(app, R.raw.vo_pet_correct, 1)
            ids["vo_pet_combo"] = sp.load(app, R.raw.vo_pet_combo, 1)
            ids["vo_pet_wrong"] = sp.load(app, R.raw.vo_pet_wrong, 1)
            ids["vo_pet_hatch_ready"] = sp.load(app, R.raw.vo_pet_hatch_ready, 1)
            ids["vo_pet_new"] = sp.load(app, R.raw.vo_pet_new, 1)
            ids["vo_pet_dup"] = sp.load(app, R.raw.vo_pet_dup, 1)
            ids["vo_pet_ssr"] = sp.load(app, R.raw.vo_pet_ssr, 1)
            ids["vo_pet_sr"] = sp.load(app, R.raw.vo_pet_sr, 1)
            ids["vo_pet_r"] = sp.load(app, R.raw.vo_pet_r, 1)
            ids["vo_pet_level"] = sp.load(app, R.raw.vo_pet_level, 1)
            ids["vo_pet_evolve"] = sp.load(app, R.raw.vo_pet_evolve, 1)
            ids["vo_pet_finish"] = sp.load(app, R.raw.vo_pet_finish, 1)
            ids["vo_pet_modes"] = sp.load(app, R.raw.vo_pet_modes, 1)
            ids["vo_monopoly_welcome"] = sp.load(app, R.raw.vo_monopoly_welcome, 1)
            ids["vo_monopoly_roll"] = sp.load(app, R.raw.vo_monopoly_roll, 1)
            ids["vo_monopoly_move"] = sp.load(app, R.raw.vo_monopoly_move, 1)
            ids["vo_monopoly_qhere"] = sp.load(app, R.raw.vo_monopoly_qhere, 1)
            ids["vo_monopoly_correct"] = sp.load(app, R.raw.vo_monopoly_correct, 1)
            ids["vo_monopoly_correctFull"] = sp.load(app, R.raw.vo_monopoly_correctfull, 1)
            ids["vo_monopoly_wrong"] = sp.load(app, R.raw.vo_monopoly_wrong, 1)
            ids["vo_monopoly_finish"] = sp.load(app, R.raw.vo_monopoly_finish, 1)
            ids["vo_tower_welcome"] = sp.load(app, R.raw.vo_tower_welcome, 1)
            ids["vo_tower_wave"] = sp.load(app, R.raw.vo_tower_wave, 1)
            ids["vo_tower_qhere"] = sp.load(app, R.raw.vo_tower_qhere, 1)
            ids["vo_tower_correct"] = sp.load(app, R.raw.vo_tower_correct, 1)
            ids["vo_tower_correctFull"] = sp.load(app, R.raw.vo_tower_correctfull, 1)
            ids["vo_tower_wrong"] = sp.load(app, R.raw.vo_tower_wrong, 1)
            ids["vo_tower_finish"] = sp.load(app, R.raw.vo_tower_finish, 1)
            ids["vo_match_welcome"] = sp.load(app, R.raw.vo_match_welcome, 1)
            ids["vo_match_level"] = sp.load(app, R.raw.vo_match_level, 1)
            ids["vo_match_qhere"] = sp.load(app, R.raw.vo_match_qhere, 1)
            ids["vo_match_correct"] = sp.load(app, R.raw.vo_match_correct, 1)
            ids["vo_match_correctFull"] = sp.load(app, R.raw.vo_match_correctfull, 1)
            ids["vo_match_wrong"] = sp.load(app, R.raw.vo_match_wrong, 1)
            ids["vo_match_finish"] = sp.load(app, R.raw.vo_match_finish, 1)
            ids["vo_cards_welcome"] = sp.load(app, R.raw.vo_cards_welcome, 1)
            ids["vo_cards_level"] = sp.load(app, R.raw.vo_cards_level, 1)
            ids["vo_cards_ssr"] = sp.load(app, R.raw.vo_cards_ssr, 1)
            ids["vo_cards_sr"] = sp.load(app, R.raw.vo_cards_sr, 1)
            ids["vo_cards_r"] = sp.load(app, R.raw.vo_cards_r, 1)
            ids["vo_cards_dup"] = sp.load(app, R.raw.vo_cards_dup, 1)
            ids["vo_cards_wrong"] = sp.load(app, R.raw.vo_cards_wrong, 1)
            ids["vo_cards_finish"] = sp.load(app, R.raw.vo_cards_finish, 1)
            // Encouragement ladder (1..7+ in a row), Arcade Hall and Memory Flip.
            ids["vo_enc_nice"] = sp.load(app, R.raw.vo_enc_nice, 1)
            ids["vo_enc_goodjob"] = sp.load(app, R.raw.vo_enc_goodjob, 1)
            ids["vo_enc_great"] = sp.load(app, R.raw.vo_enc_great, 1)
            ids["vo_enc_awesome"] = sp.load(app, R.raw.vo_enc_awesome, 1)
            ids["vo_enc_amazing"] = sp.load(app, R.raw.vo_enc_amazing, 1)
            ids["vo_enc_unstoppable"] = sp.load(app, R.raw.vo_enc_unstoppable, 1)
            ids["vo_enc_legendary"] = sp.load(app, R.raw.vo_enc_legendary, 1)
            ids["vo_lobby_welcome"] = sp.load(app, R.raw.vo_lobby_welcome, 1)
            ids["vo_memory_welcome"] = sp.load(app, R.raw.vo_memory_welcome, 1)
            ids["vo_memory_stage"] = sp.load(app, R.raw.vo_memory_stage, 1)
            ids["vo_memory_match"] = sp.load(app, R.raw.vo_memory_match, 1)
            ids["vo_memory_miss"] = sp.load(app, R.raw.vo_memory_miss, 1)
            ids["vo_memory_finish"] = sp.load(app, R.raw.vo_memory_finish, 1)
            ids["vo_pie_welcome"] = sp.load(app, R.raw.vo_pie_welcome, 1)
            ids["vo_pie_correct"] = sp.load(app, R.raw.vo_pie_correct, 1)
            ids["vo_pie_wrong"] = sp.load(app, R.raw.vo_pie_wrong, 1)
            ids["vo_pie_finish"] = sp.load(app, R.raw.vo_pie_finish, 1)
        }.onFailure { Log.w(TAG, "sound pool unavailable", it) }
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
     * Plays a bundled English announcer clip, e.g. "cards_ssr" / "tower_correct". Consecutive
     * right-answer lines ("*_correct") climb a seven-step encouragement ladder; a wrong answer
     * resets it. Only one announcer voice plays at a time, and a Memory Flip word/sentence
     * sequence owns the voice channel while it runs so the two never overlap.
     */
    fun voice(key: String) {
        if (released || !Study.voiceEnglish || !Study.sfxOn) return
        if (seqPlaying) return
        val sp = pool ?: return
        val mapped = when {
            key.endsWith("_correct") -> {
                correctStreak = (correctStreak + 1).coerceAtMost(99)
                LADDER[(correctStreak - 1).coerceIn(0, LADDER.lastIndex)]
            }
            key.endsWith("_wrong") -> {
                correctStreak = 0
                key
            }
            key.endsWith("_finish") || key.endsWith("_welcome") -> {
                correctStreak = 0
                key
            }
            else -> key
        }
        val id = ids["vo_$mapped"] ?: return
        if (id == 0) return
        runCatching {
            if (voiceStream != 0) sp.stop(voiceStream)
            voiceStream = sp.play(id, 1f, 1f, 2, 0, 1f)
        }
        duck(2400L)
    }

    /** Stops the announcer clip that is currently sounding (Memory Flip takes over the channel). */
    fun stopVoice() {
        main.post {
            val sp = pool ?: return@post
            runCatching { if (voiceStream != 0) sp.stop(voiceStream) }
            voiceStream = 0
        }
    }

    /** Stops a running word/sentence sequence (Pie Rain cuts the answer clip on a wrong catch). */
    fun stopSequence() {
        main.post { stopSeqLocked() }
    }

    /** Stops any running sequence and then plays an announcer clip (Pie Rain's wrong-answer line). */
    fun voiceInterrupt(key: String) {
        main.post {
            stopSeqLocked()
            voice(key)
        }
    }

    /**
     * Plays a Memory Flip match sequence: word clip then sentence clip, one MediaPlayer after the
     * other. [onPart] is called on the main thread when each non-empty clip starts; [onDone] after
     * the last clip ends. Empty entries are skipped (the page shows their subtitle without audio).
     */
    fun playSequence(paths: List<String>, onPart: (Int) -> Unit, onDone: () -> Unit) {
        main.post {
            if (released || !Study.sfxOn) { onDone(); return@post }
            stopSeqLocked()
            val sp = pool
            if (sp != null && voiceStream != 0) runCatching { sp.stop(voiceStream) }
            voiceStream = 0
            seqToken += 1
            val token = seqToken
            seqPlaying = true
            if (bgm?.isPlaying == true) duck(90000L)
            playSeqAt(token, paths, 0, onPart, onDone)
        }
    }

    private fun playSeqAt(token: Int, paths: List<String>, index: Int, onPart: (Int) -> Unit, onDone: () -> Unit) {
        if (token != seqToken || released) return
        if (index >= paths.size) {
            seqPlaying = false
            restoreDuck()
            onDone()
            return
        }
        val path = paths[index]
        if (path.isEmpty()) {
            playSeqAt(token, paths, index + 1, onPart, onDone)
            return
        }
        onPart(index)
        val mp = MediaPlayer()
        seqPlayer = mp
        try {
            when {
                path.startsWith("asset:") -> {
                    val rel = path.removePrefix("asset:")
                    val afd = app.assets.openFd(rel)
                    afd.use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                }
                path.startsWith("file:") -> mp.setDataSource(path.removePrefix("file:"))
                path.startsWith("/") -> mp.setDataSource(path)
                else -> mp.setDataSource(path)
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            mp.setAudioAttributes(attrs)
            mp.setOnPreparedListener { player ->
                if (token != seqToken || released) { runCatching { player.release() }; return@setOnPreparedListener }
                runCatching { player.start() }
                val dur = runCatching { player.duration }.getOrDefault(1500).toLong().coerceIn(600L, 12000L)
                duck(max(dur + 350L, 1200L))
            }
            mp.setOnCompletionListener { player ->
                runCatching { player.release() }
                if (seqPlayer === player) seqPlayer = null
                playSeqAt(token, paths, index + 1, onPart, onDone)
            }
            mp.setOnErrorListener { player, _, _ ->
                runCatching { player.release() }
                if (seqPlayer === player) seqPlayer = null
                playSeqAt(token, paths, index + 1, onPart, onDone)
                true
            }
            mp.prepareAsync()
        } catch (t: Throwable) {
            runCatching { mp.release() }
            if (seqPlayer === mp) seqPlayer = null
            playSeqAt(token, paths, index + 1, onPart, onDone)
        }
    }

    private fun stopSeqLocked() {
        seqToken += 1
        val p = seqPlayer
        seqPlayer = null
        if (p != null) {
            runCatching { if (p.isPlaying) p.stop() }
            runCatching { p.release() }
        }
        seqPlaying = false
        restoreDuck()
    }

    private fun duck(ms: Long) {
        main.removeCallbacks(duckRestore)
        runCatching { bgm?.setVolume(BGM_DUCK, BGM_DUCK) }
        main.postDelayed(duckRestore, ms)
    }

    private fun restoreDuck() {
        main.removeCallbacks(duckRestore)
        runCatching { bgm?.setVolume(BGM_BASE, BGM_BASE) }
    }

    /** Kept for bridge compatibility; voice now comes from bundled clips via [voice]. */
    @Suppress("unused")
    fun speak(text: String) {
        // no-op: the device TTS is no longer used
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
                    bgm?.setVolume(BGM_BASE, BGM_BASE)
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
        stopSeqLocked()
        main.removeCallbacks(duckRestore)
        runCatching { bgm?.stop() }
        runCatching { bgm?.release() }
        bgm = null
        runCatching { pool?.release() }
        pool = null
    }

    companion object {
        private const val TAG = "ArcadeAudio"
        private const val BGM_BASE = 0.2f
        private const val BGM_DUCK = 0.05f
        private val LADDER = listOf(
            "enc_nice", "enc_goodjob", "enc_great", "enc_awesome",
            "enc_amazing", "enc_unstoppable", "enc_legendary",
        )
    }
}
