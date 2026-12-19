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

    /** Plays a bundled English announcer clip, e.g. "cards_ssr" / "tower_correct". */
    fun voice(key: String) {
        if (released || !Study.voiceEnglish || !Study.sfxOn) return
        val sp = pool ?: return
        val id = ids["vo_$key"] ?: return
        if (id == 0) return
        runCatching { sp.play(id, 1f, 1f, 2, 0, 1f) }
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
        runCatching { bgm?.stop() }
        runCatching { bgm?.release() }
        bgm = null
        runCatching { pool?.release() }
        pool = null
    }

    companion object {
        private const val TAG = "ArcadeAudio"
    }
}
