package uz.mindprotocol

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool

class GameAudioManager(private val context: Context) {
    var musicEnabled: Boolean = true
    var sfxEnabled: Boolean = true
    private var musicVolume = 0.16f
    private var sfxVolume = 0.65f
    private var music: MediaPlayer? = null
    private var soundPool: SoundPool? = null
    private val sounds = mutableMapOf<Int, Int>()

    fun init() {
        if (soundPool != null) return
        soundPool = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()).build()
        listOf(
            R.raw.sfx_click, R.raw.sfx_select, R.raw.sfx_success, R.raw.sfx_fail,
            R.raw.sfx_timeout, R.raw.sfx_level_complete, R.raw.sfx_chapter_complete,
            R.raw.sfx_unlock, R.raw.sfx_achievement, R.raw.sfx_final_victory
        ).forEach { id -> sounds[id] = soundPool!!.load(context, id, 1) }
    }

    fun setMusicEnabled(value: Boolean) {
        musicEnabled = value
        if (value) startMusic() else pauseMusic()
    }
    fun setSfxEnabled(value: Boolean) { sfxEnabled = value }
    fun setMusicVolume(value: Float) {
        musicVolume = value.coerceIn(0f, 1f)
        music?.setVolume(musicVolume, musicVolume)
    }
    fun setSfxVolume(value: Float) { sfxVolume = value.coerceIn(0f, 1f) }

    fun startMusic() {
        if (!musicEnabled) return
        if (music == null) {
            music = MediaPlayer.create(context, R.raw.mind_ambient)?.apply {
                isLooping = true
                setVolume(musicVolume, musicVolume)
            }
        }
        music?.start()
    }
    fun pauseMusic() { if (music?.isPlaying == true) music?.pause() }
    fun resumeMusic() { if (musicEnabled) music?.start() }

    fun play(resId: Int) {
        if (!sfxEnabled) return
        val sid = sounds[resId] ?: run {
            val loaded = soundPool?.load(context, resId, 1) ?: return
            sounds[resId] = loaded
            loaded
        }
        soundPool?.play(sid, sfxVolume, sfxVolume, 1, 0, 1f)
    }

    fun release() {
        music?.release(); music = null
        soundPool?.release(); soundPool = null
        sounds.clear()
    }
}
