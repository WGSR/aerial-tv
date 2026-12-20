package app.orchard.tv.ui.study

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.media.audiofx.LoudnessEnhancer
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
    private val rawIds = HashMap<String, Int>()
    private var bgm: MediaPlayer? = null
    private var bgmTried = false
    private var released = false
    private var correctStreak = 0
    private var voicePlayer: MediaPlayer? = null
    private var voiceEnhancer: LoudnessEnhancer? = null
    private var voiceToken = 0
    private var seqPlayer: MediaPlayer? = null
    private var seqEnhancer: LoudnessEnhancer? = null
    private var seqToken = 0
    @Volatile
    private var seqPlaying = false
    private var ducked = false
    private val duckRestore = Runnable {
        ducked = false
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
            rawIds["vo_pet_welcome"] = R.raw.vo_pet_welcome
            rawIds["vo_pet_hatch"] = R.raw.vo_pet_hatch
            rawIds["vo_pet_grow"] = R.raw.vo_pet_grow
            rawIds["vo_pet_correct"] = R.raw.vo_pet_correct
            rawIds["vo_pet_combo"] = R.raw.vo_pet_combo
            rawIds["vo_pet_wrong"] = R.raw.vo_pet_wrong
            rawIds["vo_pet_hatch_ready"] = R.raw.vo_pet_hatch_ready
            rawIds["vo_pet_new"] = R.raw.vo_pet_new
            rawIds["vo_pet_dup"] = R.raw.vo_pet_dup
            rawIds["vo_pet_ssr"] = R.raw.vo_pet_ssr
            rawIds["vo_pet_sr"] = R.raw.vo_pet_sr
            rawIds["vo_pet_r"] = R.raw.vo_pet_r
            rawIds["vo_pet_level"] = R.raw.vo_pet_level
            rawIds["vo_pet_evolve"] = R.raw.vo_pet_evolve
            rawIds["vo_pet_finish"] = R.raw.vo_pet_finish
            rawIds["vo_pet_modes"] = R.raw.vo_pet_modes
            rawIds["vo_monopoly_welcome"] = R.raw.vo_monopoly_welcome
            rawIds["vo_monopoly_roll"] = R.raw.vo_monopoly_roll
            rawIds["vo_monopoly_move"] = R.raw.vo_monopoly_move
            rawIds["vo_monopoly_qhere"] = R.raw.vo_monopoly_qhere
            rawIds["vo_monopoly_correct"] = R.raw.vo_monopoly_correct
            rawIds["vo_monopoly_correctFull"] = R.raw.vo_monopoly_correctfull
            rawIds["vo_monopoly_wrong"] = R.raw.vo_monopoly_wrong
            rawIds["vo_monopoly_finish"] = R.raw.vo_monopoly_finish
            rawIds["vo_tower_welcome"] = R.raw.vo_tower_welcome
            rawIds["vo_tower_wave"] = R.raw.vo_tower_wave
            rawIds["vo_tower_qhere"] = R.raw.vo_tower_qhere
            rawIds["vo_tower_correct"] = R.raw.vo_tower_correct
            rawIds["vo_tower_correctFull"] = R.raw.vo_tower_correctfull
            rawIds["vo_tower_wrong"] = R.raw.vo_tower_wrong
            rawIds["vo_tower_finish"] = R.raw.vo_tower_finish
            rawIds["vo_match_welcome"] = R.raw.vo_match_welcome
            rawIds["vo_match_level"] = R.raw.vo_match_level
            rawIds["vo_match_qhere"] = R.raw.vo_match_qhere
            rawIds["vo_match_correct"] = R.raw.vo_match_correct
            rawIds["vo_match_correctFull"] = R.raw.vo_match_correctfull
            rawIds["vo_match_wrong"] = R.raw.vo_match_wrong
            rawIds["vo_match_finish"] = R.raw.vo_match_finish
            rawIds["vo_cards_welcome"] = R.raw.vo_cards_welcome
            rawIds["vo_cards_level"] = R.raw.vo_cards_level
            rawIds["vo_cards_ssr"] = R.raw.vo_cards_ssr
            rawIds["vo_cards_sr"] = R.raw.vo_cards_sr
            rawIds["vo_cards_r"] = R.raw.vo_cards_r
            rawIds["vo_cards_dup"] = R.raw.vo_cards_dup
            rawIds["vo_cards_wrong"] = R.raw.vo_cards_wrong
            rawIds["vo_cards_finish"] = R.raw.vo_cards_finish
            // Encouragement ladder (1..7+ in a row), Arcade Hall and Memory Flip.
            rawIds["vo_enc_nice"] = R.raw.vo_enc_nice
            rawIds["vo_enc_goodjob"] = R.raw.vo_enc_goodjob
            rawIds["vo_enc_great"] = R.raw.vo_enc_great
            rawIds["vo_enc_awesome"] = R.raw.vo_enc_awesome
            rawIds["vo_enc_amazing"] = R.raw.vo_enc_amazing
            rawIds["vo_enc_unstoppable"] = R.raw.vo_enc_unstoppable
            rawIds["vo_enc_legendary"] = R.raw.vo_enc_legendary
            rawIds["vo_lobby_welcome"] = R.raw.vo_lobby_welcome
            rawIds["vo_memory_welcome"] = R.raw.vo_memory_welcome
            rawIds["vo_memory_stage"] = R.raw.vo_memory_stage
            rawIds["vo_memory_match"] = R.raw.vo_memory_match
            rawIds["vo_memory_miss"] = R.raw.vo_memory_miss
            rawIds["vo_memory_finish"] = R.raw.vo_memory_finish
            rawIds["vo_pie_welcome"] = R.raw.vo_pie_welcome
            rawIds["vo_pie_correct"] = R.raw.vo_pie_correct
            rawIds["vo_pie_wrong"] = R.raw.vo_pie_wrong
            rawIds["vo_pie_finish"] = R.raw.vo_pie_finish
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

    /** Plays an announcer clip on the main thread; safe to call from the JS bridge thread. */
    fun voice(key: String) {
        main.post { voiceNow(key) }
    }

    private fun voiceNow(key: String) {
        if (released || !Study.voiceEnglish || !Study.sfxOn) return
        if (seqPlaying) return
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
        val resId = rawIds["vo_$mapped"] ?: return
        startVoiceClip(resId)
    }

    /**
     * Announcer lines play through a MediaPlayer instead of the SoundPool: MediaPlayer prepares
     * asynchronously so the very first welcome line can no longer be dropped while clips are still
     * loading, and its audio session accepts a LoudnessEnhancer gain (voice is +50%, 3.52 dB).
     */
    private fun startVoiceClip(resId: Int) {
        stopVoiceLocked()
        val token = voiceToken
        val mp = MediaPlayer()
        voicePlayer = mp
        try {
            app.resources.openRawResourceFd(resId).use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            voiceEnhancer = attachBoost(mp)
            mp.setOnPreparedListener { player ->
                if (token != voiceToken || released) {
                    runCatching { player.release() }
                } else {
                    runCatching { player.start() }
                }
            }
            mp.setOnCompletionListener { player ->
                if (voicePlayer === player) releaseVoiceLocked() else runCatching { player.release() }
            }
            mp.setOnErrorListener { player, _, _ ->
                if (voicePlayer === player) releaseVoiceLocked() else runCatching { player.release() }
                true
            }
            mp.prepareAsync()
        } catch (t: Throwable) {
            Log.w(TAG, "voice clip unavailable", t)
            if (voicePlayer === mp) releaseVoiceLocked() else runCatching { mp.release() }
            return
        }
        // Voice always wins: push BGM right down until the clip finishes.
        duck(90000L)
    }

    /** Stops the announcer clip that is currently sounding (Memory Flip takes over the channel). */
    fun stopVoice() {
        main.post { stopVoiceLocked() }
    }

    private fun stopVoiceLocked() {
        voiceToken += 1
        releaseEnhancer(voiceEnhancer)
        voiceEnhancer = null
        val p = voicePlayer
        voicePlayer = null
        if (p != null) {
            runCatching { if (p.isPlaying) p.stop() }
            runCatching { p.release() }
        }
        if (!seqPlaying) restoreDuck()
    }

    private fun releaseVoiceLocked() {
        stopVoiceLocked()
    }

    /** Stops a running word/sentence sequence (Pie Rain cuts the answer clip on a wrong catch). */
    fun stopSequence() {
        main.post { stopSeqLocked() }
    }

    /** Stops any running sequence and then plays an announcer clip (Pie Rain's wrong-answer line). */
    fun voiceInterrupt(key: String) {
        main.post {
            stopSeqLocked()
            voiceNow(key)
        }
    }

    /** +50% loudness (3.52 dB) for speech; returns null on devices without a loudness enhancer. */
    private fun attachBoost(mp: MediaPlayer): LoudnessEnhancer? = runCatching {
        LoudnessEnhancer(mp.audioSessionId).apply {
            setTargetGain(VOICE_GAIN_MB)
            enabled = true
        }
    }.onFailure { Log.w(TAG, "loudness enhancer unavailable", it) }.getOrNull()

    private fun releaseEnhancer(e: LoudnessEnhancer?) {
        if (e == null) return
        runCatching { e.enabled = false }
        runCatching { e.release() }
    }

    /**
     * Plays a Memory Flip match / Pie Rain answer sequence: the clips play one MediaPlayer after
     * the other with the same +50% speech boost. [onPart] is called on the main thread when each
     * non-empty clip starts; [onDone] after the last clip ends. Empty entries are skipped.
     */
    fun playSequence(paths: List<String>, onPart: (Int) -> Unit, onDone: () -> Unit) {
        main.post {
            if (released || !Study.sfxOn) { onDone(); return@post }
            stopSeqLocked()
            stopVoiceLocked()
            seqToken += 1
            val token = seqToken
            seqPlaying = true
            duck(90000L)
            playSeqAt(token, paths, 0, onPart, onDone)
        }
    }

    private fun playSeqAt(token: Int, paths: List<String>, index: Int, onPart: (Int) -> Unit, onDone: () -> Unit) {
        if (token != seqToken || released) return
        if (index >= paths.size) {
            seqPlaying = false
            releaseEnhancer(seqEnhancer)
            seqEnhancer = null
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
            seqEnhancer = attachBoost(mp)
            mp.setOnPreparedListener { player ->
                if (token != seqToken || released) { runCatching { player.release() }; return@setOnPreparedListener }
                runCatching { player.start() }
                val dur = runCatching { player.duration }.getOrDefault(1500).toLong().coerceIn(600L, 12000L)
                duck(max(dur + 350L, 1200L))
            }
            mp.setOnCompletionListener { player ->
                runCatching { player.release() }
                if (seqPlayer === player) {
                    seqPlayer = null
                    releaseEnhancer(seqEnhancer)
                    seqEnhancer = null
                }
                playSeqAt(token, paths, index + 1, onPart, onDone)
            }
            mp.setOnErrorListener { player, _, _ ->
                runCatching { player.release() }
                if (seqPlayer === player) {
                    seqPlayer = null
                    releaseEnhancer(seqEnhancer)
                    seqEnhancer = null
                }
                playSeqAt(token, paths, index + 1, onPart, onDone)
                true
            }
            mp.prepareAsync()
        } catch (t: Throwable) {
            runCatching { mp.release() }
            if (seqPlayer === mp) {
                seqPlayer = null
                releaseEnhancer(seqEnhancer)
                seqEnhancer = null
            }
            playSeqAt(token, paths, index + 1, onPart, onDone)
        }
    }

    private fun stopSeqLocked() {
        seqToken += 1
        releaseEnhancer(seqEnhancer)
        seqEnhancer = null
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
        ducked = true
        main.removeCallbacks(duckRestore)
        runCatching { bgm?.setVolume(BGM_DUCK, BGM_DUCK) }
        main.postDelayed(duckRestore, ms)
    }

    private fun restoreDuck() {
        ducked = false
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
                    val vol = if (ducked) BGM_DUCK else BGM_BASE
                    bgm?.setVolume(vol, vol)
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
        stopVoiceLocked()
        main.removeCallbacks(duckRestore)
        runCatching { bgm?.stop() }
        runCatching { bgm?.release() }
        bgm = null
        runCatching { pool?.release() }
        pool = null
    }

    companion object {
        private const val TAG = "ArcadeAudio"
        private const val BGM_BASE = 0.14f
        private const val BGM_DUCK = 0.02f
        /** +50% speech loudness: 20 * log10(1.5) = 3.52 dB = 3520 mB. */
        private const val VOICE_GAIN_MB = 3520
        private val LADDER = listOf(
            "enc_nice", "enc_goodjob", "enc_great", "enc_awesome",
            "enc_amazing", "enc_unstoppable", "enc_legendary",
        )
    }
}
