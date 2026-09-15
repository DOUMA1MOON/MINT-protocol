package uz.mindprotocol

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.SeekBar
import android.widget.EditText
import android.text.InputType
import java.util.Locale
import android.os.CountDownTimer
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlin.math.max

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("mind_protocol", Context.MODE_PRIVATE) }
    private val repository: TaskRepository = LocalTaskRepository()
    private var lang = "ru"
    private var nickname = ""
    private var level = 0
    private var xp = 0
    private var score = 0
    private var streak = 0
    private var bestStreak = 0
    private var attempts = 0
    private var correctAnswers = 0
    private var completed = 0
    private val levelBest = mutableMapOf<Int, Int>()
    private val levelBestTime = mutableMapOf<Int, Long>()
    private val levelAttempts = mutableMapOf<Int, Int>()
    private val levelCorrectAttempts = mutableMapOf<Int, Int>()
    private val levelCorrect = mutableSetOf<Int>()
    private val unlockedAchievements = mutableSetOf<String>()
    private var currentScreen = "home"
    private var timer: CountDownTimer? = null
    private var levelStartedAt = 0L
    private var activeTaskId = -1
    private var answerLocked = false
    private var timerRemainingMillis = 0L
    private var timerDeadlineElapsed = 0L
    private val audio by lazy { GameAudioManager(this) }
    private var musicVolume = 0.16f
    private var sfxVolume = 0.65f
    private val saveSchema = 4

    private val bg = Color.rgb(9, 13, 21)
    private val cardBg = Color.rgb(20, 27, 39)
    private val accent = Color.rgb(82, 103, 180)
    private val textColor = Color.WHITE
    private val muted = Color.rgb(165, 175, 195)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        load()
        audio.init()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentScreen == "home") finish()
                else if (currentScreen == "nickname") finish()
                else home()
            }
        })
        if (!prefs.getBoolean("age_confirmed", false)) {
            ageGate()
        } else if (nickname.isBlank()) {
            nicknameGate()
        } else {
            home()
        }
        startMusic()
    }

    override fun onStop() {
        save()
        super.onStop()
    }

    override fun onDestroy() {
        timer?.cancel()
        audio.release()
        super.onDestroy()
    }

    private fun tr(ru: String, en: String, uz: String) = when (lang) {
        "en" -> en
        "uz" -> uz
        else -> ru
    }

    private fun load() {
        val schema = prefs.getInt("save_schema", 1)
        lang = (prefs.getString("lang", "ru") ?: "ru").let { if (it in setOf("ru", "en", "uz")) it else "ru" }
        nickname = prefs.getString("nickname", "")?.trim()?.replace(Regex("\\s+"), " ")?.take(20) ?: ""
        level = prefs.getInt("level", 0).coerceIn(0, 100)
        xp = prefs.getInt("xp", 0).coerceIn(0, 1_000_000_000)
        score = prefs.getInt("score", 0).coerceIn(0, 1_000_000_000)
        streak = prefs.getInt("streak", 0).coerceIn(0, 100)
        bestStreak = prefs.getInt("best", 0).coerceIn(0, 100)
        attempts = prefs.getInt("attempts", 0).coerceIn(0, 1_000_000_000)
        correctAnswers = prefs.getInt("correct_answers", 0).coerceIn(0, attempts)
        musicVolume = (prefs.getInt("music_volume", 16) / 100f).coerceIn(0f, 1f)
        sfxVolume = (prefs.getInt("sfx_volume", 65) / 100f).coerceIn(0f, 1f)
        levelBest.clear(); levelBestTime.clear(); levelAttempts.clear(); levelCorrectAttempts.clear(); levelCorrect.clear(); unlockedAchievements.clear()
        for (id in 1..100) {
            val bestValue = prefs.getInt("best_$id", 0)
            val triesValue = prefs.getInt("tries_$id", 0)
            if (bestValue > 0) levelBest[id] = bestValue
            if (triesValue > 0) levelAttempts[id] = triesValue
            val correctValue = prefs.getInt("correct_tries_$id", 0)
            if (correctValue > 0) levelCorrectAttempts[id] = correctValue
            if (prefs.getBoolean("done_$id", false) && id <= level) levelCorrect.add(id)
            val bestTime = prefs.getLong("best_time_$id", 0L)
            if (bestTime > 0) levelBestTime[id] = bestTime
        }
        val storedAchievements = prefs.getStringSet("achievements", emptySet()) ?: emptySet()
        unlockedAchievements.addAll(storedAchievements)
        var contiguous = 0
        while (contiguous < 100 && levelCorrect.contains(contiguous + 1)) contiguous++
        level = minOf(level, contiguous)
        completed = levelCorrect.count { it <= level }
        refreshAchievements(playSound = false)
    }

    private fun refreshAchievements(playSound: Boolean = true) {
        val candidates = listOf(
            "first" to (level >= 1),
            "chapter1" to (level >= 10),
            "chapter2" to (level >= 20),
            "half" to (level >= 50),
            "complete" to (level >= 100),
            "streak5" to (bestStreak >= 5),
            "streak10" to (bestStreak >= 10),
            "accurate50" to (correctAnswers >= 50),
            "noMistakes" to (attempts > 0 && correctAnswers == attempts)
        )
        var changed = false
        for ((key, condition) in candidates) {
            if (condition && unlockedAchievements.add(key)) {
                changed = true
                if (playSound) sfx(R.raw.sfx_achievement)
            }
        }
        if (changed) save()
    }

    private fun chapterAverageTime(chapter: Int): Long? {
        val start = (chapter - 1) * 10 + 1
        val times = (start..start + 9).mapNotNull { levelBestTime[it] }.filter { it > 0 }
        return if (times.isEmpty()) null else times.average().toLong()
    }

    private fun save() {
        val editor = prefs.edit()
            .putInt("save_schema", saveSchema)
            .putString("lang", lang)
            .putString("nickname", nickname)
            .putInt("level", level)
            .putInt("xp", xp)
            .putInt("score", score)
            .putInt("streak", streak)
            .putInt("best", bestStreak)
            .putInt("attempts", attempts)
            .putInt("correct_answers", correctAnswers)
            .putInt("completed", completed)
            .putInt("music_volume", (musicVolume * 100).toInt())
            .putInt("sfx_volume", (sfxVolume * 100).toInt())
            .putStringSet("achievements", unlockedAchievements)
        for ((id, bestValue) in levelBest) editor.putInt("best_$id", bestValue)
        for ((id, triesValue) in levelAttempts) editor.putInt("tries_$id", triesValue)
        for ((id, correctValue) in levelCorrectAttempts) editor.putInt("correct_tries_$id", correctValue)
        for (id in levelCorrect) editor.putBoolean("done_$id", true)
        for ((id, bestTime) in levelBestTime) editor.putLong("best_time_$id", bestTime)
        editor.apply()
    }

    private fun canEnterLevel(id: Int): Boolean = id in 1..100 && (id <= level || id == level + 1)

    private fun completeCurrentLevel(t: Task, correct: Boolean) {
        if (!correct) return
        levelCorrect.add(t.id)
        if (t.id == level + 1) level = t.id
        completed = levelCorrect.count { it <= level }
    }

    private fun startMusic() {
        audio.musicEnabled = prefs.getBoolean("music", true)
        audio.setMusicVolume(musicVolume)
        audio.startMusic()
    }

    private fun sfx(resId: Int) {
        audio.sfxEnabled = prefs.getBoolean("sfx", true)
        audio.setSfxVolume(sfxVolume)
        audio.play(resId)
    }

    private fun setMusicVolume(value: Int) {
        musicVolume = (value.coerceIn(0, 100) / 100f)
        audio.setMusicVolume(musicVolume)
        save()
    }

    private fun setSfxVolume(value: Int) {
        sfxVolume = (value.coerceIn(0, 100) / 100f)
        audio.setSfxVolume(sfxVolume)
        save()
    }

    override fun onPause() {
        // Pause the CountDownTimer, but keep the absolute elapsedRealtime deadline.
        // This makes time spent in the background count against the task.
        if (timerDeadlineElapsed > 0L) {
            timerRemainingMillis = (timerDeadlineElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }
        cancelActiveTimer(clearRemaining = false, clearDeadline = false)
        save()
        super.onPause()
        audio.pauseMusic()
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("music", true)) audio.resumeMusic()
        if (!answerLocked && activeTaskId > 0 && timerDeadlineElapsed > 0L) {
            repository.getTask(activeTaskId)?.let { t ->
                val remaining = (timerDeadlineElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                timerRemainingMillis = remaining
                if (remaining <= 0L) {
                    timerDeadlineElapsed = 0L
                    if (currentScreen == "memory") memoryQuestion(t) else answer(t, false, true)
                } else if (currentScreen == "memory") {
                    startMemoryTimer(t)
                } else if (currentScreen == "task" && t.seconds > 0) {
                    startTimerIfNeeded(t)
                }
            }
        }
    }

    private fun cancelActiveTimer(clearRemaining: Boolean = true, clearDeadline: Boolean = true) {
        timer?.cancel()
        timer = null
        if (clearDeadline) timerDeadlineElapsed = 0L
        if (clearRemaining) timerRemainingMillis = 0L
    }

    private fun ageGate() {
        AlertDialog.Builder(this)
            .setTitle(tr("Возрастное ограничение 16+", "Age restriction 16+", "Yosh cheklovi 16+"))
            .setMessage(tr(
                "Эта игра рассчитана на пользователей 16 лет и старше.",
                "This game is intended for users aged 16 and older.",
                "Bu o‘yin 16 yosh va undan kattalar uchun mo‘ljallangan."
            ))
            .setNegativeButton(tr("Выйти", "Exit", "Chiqish")) { _, _ -> finish() }
            .setPositiveButton(tr("Мне 16+", "I am 16+", "Men 16+man")) { _, _ ->
                prefs.edit().putBoolean("age_confirmed", true).apply()
                save()
                if (nickname.isBlank()) nicknameGate() else home()
            }
            .setCancelable(false)
            .show()
    }

    private fun nicknameGate() {
        val input = EditText(this).apply {
            hint = tr("Введите ник", "Enter your nickname", "Nikni kiriting")
            setText(nickname)
            setSingleLine(true)
            maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(android.text.InputFilter.LengthFilter(20))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
            setBackgroundColor(bg)
        }
        box.addView(label("MIND PROTOCOL", 30f, true))
        box.addView(label(
            tr(
                "Создай свой профиль. Ник сохранится на этом устройстве и не будет удалён при сбросе игрового прогресса.",
                "Create your profile. Your nickname is stored on this device and is not deleted when game progress is reset.",
                "Profilingizni yarating. Nik ushbu qurilmada saqlanadi va o‘yin progressi tiklanganda o‘chirilmaydi."
            ), 15f, false, muted
        ))
        box.addView(input)
        box.addView(button(tr("Продолжить", "Continue", "Davom etish"), true).also { b ->
            b.setOnClickListener {
                val value = input.text.toString().trim().replace(Regex("\\s+"), " ")
                if (value.length < 2) {
                    input.error = tr("Ник должен содержать минимум 2 символа", "Nickname must contain at least 2 characters", "Nik kamida 2 ta belgidan iborat bo‘lishi kerak")
                    return@setOnClickListener
                }
                nickname = value.take(20)
                prefs.edit().putString("nickname", nickname).apply()
                home()
            }
        })
        setContentView(box)
        currentScreen = "nickname"
    }

    private fun base(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
            setBackgroundColor(bg)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(24, bars.top + 12, 24, bars.bottom + 12)
            insets
        }
        return root
    }

    private fun label(value: String, size: Float = 16f, bold: Boolean = false, color: Int = textColor) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            setPadding(0, 6, 0, 8)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }

    private fun card(content: View) = MaterialCardView(this).apply {
        radius = 22f
        cardElevation = 0f
        setCardBackgroundColor(cardBg)
        setContentPadding(20, 16, 20, 16)
        addView(content)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 8, 0, 8) }
    }

    private fun button(title: String, primary: Boolean = false) = MaterialButton(this).apply {
        text = title
        textSize = 15f
        isAllCaps = false
        setTextColor(textColor)
        cornerRadius = 18
        setBackgroundColor(if (primary) accent else cardBg)
        minHeight = 56
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 6, 0, 6) }
    }

    private fun show(root: View, screen: String) {
        currentScreen = screen
        setContentView(root)
    }

    private fun home() {
        cancelActiveTimer()
        activeTaskId = -1
        answerLocked = false
        val r = base()
        r.addView(label("MIND PROTOCOL", 32f, true))
        r.addView(label(
            tr("Интеллектуальная кампания • 16+", "Intellectual campaign • 16+", "Intellektual kampaniya • 16+"),
            15f, false, muted
        ))
        r.addView(card(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("👤  $nickname", 19f, true))
            addView(label(tr("Локальный профиль", "Local profile", "Lokal profil"), 13f, false, muted))
        }))

        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(label("${tr("Уровень", "Level", "Daraja")} $level / 100", 19f, true))
        panel.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = level
        })
        panel.addView(label("⭐ $xp XP   •   🏆 $score   •   🔥 $streak", 15f, false, muted))
        val playerLevel = (xp / 500) + 1
        panel.addView(label("${tr("Уровень игрока", "Player level", "O‘yinchi darajasi")}: $playerLevel", 14f, false, muted))
        r.addView(card(panel))

        r.addView(button(
            if (level < 100) "▶  ${tr("Продолжить", "Continue", "Davom etish")}"
            else "✓  ${tr("Кампания завершена", "Campaign complete", "Kampaniya tugadi")}", true
        ).also { b ->
            b.setOnClickListener {
                if (level < 100) repository.getTask(level + 1)?.let { task(it) } else stats()
            }
        })
        r.addView(button("👤  ${tr("Профиль", "Profile", "Profil")}").also { it.setOnClickListener { profile() } })
        r.addView(button("🗺  ${tr("Главы", "Chapters", "Boblar")}").also { it.setOnClickListener { chapters() } })
        r.addView(button("📊  ${tr("Статистика", "Statistics", "Statistika")}").also { it.setOnClickListener { stats() } })
        r.addView(button("🏅  ${tr("Достижения", "Achievements", "Yutuqlar")}").also { it.setOnClickListener { achievements() } })
        r.addView(button("⚙  ${tr("Настройки", "Settings", "Sozlamalar")}").also { it.setOnClickListener { settings() } })
        show(r, "home")
    }

    private fun chapters() {
        val r = base()
        r.addView(label(tr("ГЛАВЫ", "CHAPTERS", "BOBLAR"), 28f, true))
        r.addView(label(
            tr(
                "Новый уровень открывается только после успешного прохождения предыдущего.",
                "A new level unlocks only after the previous level is completed successfully.",
                "Yangi daraja faqat oldingi daraja muvaffaqiyatli tugatilgandan keyin ochiladi."
            ), 14f, false, muted
        ))

        val names = listOf(
            tr("1. Внимание", "1. Attention", "1. Diqqat"),
            tr("2. Память", "2. Memory", "2. Xotira"),
            tr("3. Логика", "3. Logic", "3. Mantiq"),
            tr("4. Закономерности", "4. Patterns", "4. Qonuniyatlar"),
            tr("5. Шифры", "5. Ciphers", "5. Shifrlar"),
            tr("6. Анализ", "6. Analysis", "6. Tahlil"),
            tr("7. Решения", "7. Decisions", "7. Qarorlar"),
            tr("8. Пространство", "8. Spatial", "8. Fazoviy"),
            tr("9. Комбо", "9. Combo", "9. Kombo"),
            tr("10. Финал", "10. Final", "10. Final")
        )

        for (chapter in 1..10) {
            val startLevel = (chapter - 1) * 10 + 1
            val chapterUnlocked = chapter == 1 || level >= startLevel - 1
            val done = (0 until 10).count { levelCorrect.contains(startLevel + it) }
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(label((if (chapterUnlocked) "" else "🔒 ") + names[chapter - 1] + "   $done/10", 18f, true))
                for (row in 0 until 2) {
                    val rowLayout = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                    for (col in 0 until 5) {
                        val id = startLevel + row * 5 + col
                        val unlocked = chapterUnlocked && (id <= level || id == level + 1)
                        val state = when {
                            levelCorrect.contains(id) -> "✓ $id"
                            unlocked -> "▶ $id"
                            else -> "🔒 $id"
                        }
                        rowLayout.addView(button(state, unlocked).apply {
                            layoutParams = LinearLayout.LayoutParams(0, 54).apply { weight = 1f; setMargins(3, 3, 3, 3) }
                            textSize = 12f
                            setOnClickListener { if (unlocked) repository.getTask(id)?.let { task(it) } }
                        })
                    }
                    content.addView(rowLayout)
                }
            }
            r.addView(card(content))
        }

        r.addView(button("← ${tr("Назад", "Back", "Orqaga")}").also { it.setOnClickListener { home() } })
        show(r, "chapters")
    }

    private fun task(t: Task) {
        cancelActiveTimer()
        activeTaskId = t.id
        answerLocked = false
        // Completed levels can be replayed. Any future level is strictly locked.
        if (!canEnterLevel(t.id)) {
            home()
            return
        }
        if (t.type == "memory" && memoryText(t) != null) {
            memory(t)
            return
        }
        val r = base()
        r.addView(label("${tr("УРОВЕНЬ", "LEVEL", "DARAJA")} ${t.id} / 100   •   ${type(t.type)}", 13f, true, muted))
        r.addView(label(when (lang) { "en" -> t.en; "uz" -> t.uz; else -> t.ru }, 23f, true))
        if (t.seconds > 0) r.addView(label("⏱ ${t.seconds}s", 16f, true, muted))
        val options = when (lang) { "en" -> t.enOptions; "uz" -> t.uzOptions; else -> t.ruOptions }
        options.forEachIndexed { i, option ->
            r.addView(button("${i + 1}   $option").also { b -> b.setOnClickListener { sfx(R.raw.sfx_select); answer(t, i == t.correct) } })
        }
        r.addView(button("← ${tr("Меню", "Menu", "Menyu")}").also { it.setOnClickListener { home() } })
        show(r, "task")
        levelStartedAt = System.currentTimeMillis()
        timerRemainingMillis = t.seconds * 1000L
        startTimerIfNeeded(t)
    }

    private fun startTimerIfNeeded(t: Task) {
        if (t.seconds <= 0 || answerLocked || activeTaskId != t.id) return
        val duration = if (timerRemainingMillis > 0L) timerRemainingMillis else t.seconds * 1000L
        timer?.cancel()
        timerRemainingMillis = duration
        timerDeadlineElapsed = SystemClock.elapsedRealtime() + duration
        timer = object : CountDownTimer(duration, 250L) {
            override fun onTick(ms: Long) {
                timerRemainingMillis = ms
                val content = window.decorView.findViewById<View>(android.R.id.content)
                val views = mutableListOf<View>()
                collect(content, views)
                views.filterIsInstance<TextView>()
                    .firstOrNull { it.text.toString().startsWith("⏱") }
                    ?.text = "⏱ ${kotlin.math.ceil(ms / 1000.0).toInt()}s"
            }
            override fun onFinish() {
                timerRemainingMillis = 0L
                timerDeadlineElapsed = 0L
                answer(t, false, true)
            }
        }.start()
    }

    private fun collect(view: View, result: MutableList<View>) {
        result.add(view)
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) collect(view.getChildAt(i), result)
        }
    }


    private fun memoryText(t: Task): String? = when (lang) {
        "en" -> t.memoryEn ?: t.memoryRu
        "uz" -> t.memoryUz ?: t.memoryRu
        else -> t.memoryRu
    }

    private fun memory(t: Task) {
        val r = base().apply { gravity = Gravity.CENTER }
        r.addView(label(tr("ЗАПОМИНАНИЕ", "MEMORY", "XOTIRA"), 28f, true))
        r.addView(label(memoryText(t) ?: "", 30f, true))
        r.addView(label("⏱ 5s", 16f, true, muted))
        show(r, "memory")
        if (timerRemainingMillis <= 0L) timerRemainingMillis = 5000L
        startMemoryTimer(t)
    }

    private fun startMemoryTimer(t: Task) {
        if (answerLocked || activeTaskId != t.id || currentScreen != "memory") return
        val duration = timerRemainingMillis.coerceIn(1L, 5000L)
        timer?.cancel()
        timerDeadlineElapsed = SystemClock.elapsedRealtime() + duration
        timer = object : CountDownTimer(duration, 250L) {
            override fun onTick(ms: Long) { timerRemainingMillis = ms }
            override fun onFinish() { timerRemainingMillis = 0L; timerDeadlineElapsed = 0L; memoryQuestion(t) }
        }.start()
    }

    private fun memoryQuestion(t: Task) {
        val r = base()
        r.addView(label("${tr("УРОВЕНЬ", "LEVEL", "DARAJA")} ${t.id} / 100", 13f, true, muted))
        r.addView(label(when (lang) { "en" -> t.en; "uz" -> t.uz; else -> t.ru }, 23f, true))
        val options = when (lang) { "en" -> t.enOptions; "uz" -> t.uzOptions; else -> t.ruOptions }
        options.forEachIndexed { i, option ->
            r.addView(button("${i + 1}   $option").also { it.setOnClickListener { answer(t, i == t.correct) } })
        }
        show(r, "task")
        timerRemainingMillis = 0L
        levelStartedAt = System.currentTimeMillis()
    }

    private fun type(s: String) = when (s) {
        "attention" -> tr("Внимание", "Attention", "Diqqat")
        "memory" -> tr("Память", "Memory", "Xotira")
        "logic" -> tr("Логика", "Logic", "Mantiq")
        "pattern" -> tr("Закономерность", "Pattern", "Qonuniyat")
        "cipher" -> tr("Шифры", "Ciphers", "Shifrlar")
        "analysis" -> tr("Анализ", "Analysis", "Tahlil")
        "decision" -> tr("Решение", "Decision", "Qaror")
        "spatial" -> tr("Пространство", "Spatial", "Fazoviy")
        "combined" -> tr("Комбо", "Combo", "Kombo")
        else -> tr("Финал", "Final", "Final")
    }

    private fun answer(t: Task, correct: Boolean, timedOut: Boolean = false) {
        if (answerLocked || activeTaskId != t.id) return
        answerLocked = true
        cancelActiveTimer()
        attempts++
        if (correct) sfx(R.raw.sfx_success) else sfx(if (timedOut) R.raw.sfx_timeout else R.raw.sfx_fail)
        val elapsed = if (levelStartedAt > 0L) (System.currentTimeMillis() - levelStartedAt).coerceAtLeast(0L) else 0L
        val firstSuccessfulCompletion = correct && !levelCorrect.contains(t.id)
        val gain = if (firstSuccessfulCompletion) 100 + (streak + 1) * 10 else 0
        if (correct) {
            correctAnswers++
            if (firstSuccessfulCompletion) {
                streak++
                bestStreak = max(bestStreak, streak)
                xp += 100
                score += gain
            }
        } else {
            streak = 0
        }
        levelAttempts[t.id] = (levelAttempts[t.id] ?: 0) + 1
        if (correct) {
            levelCorrectAttempts[t.id] = (levelCorrectAttempts[t.id] ?: 0) + 1
            levelCorrect.add(t.id)
            if (firstSuccessfulCompletion) {
                levelBest[t.id] = max(levelBest[t.id] ?: 0, gain)
            }
            if (elapsed > 0) levelBestTime[t.id] = minOf(levelBestTime[t.id] ?: Long.MAX_VALUE, elapsed)
        }
        completeCurrentLevel(t, correct)
        refreshAchievements()
        save()

        val r = base().apply { gravity = Gravity.CENTER }
        r.addView(label(
            if (correct) "✓  ${tr("Правильно!", "Correct!", "To‘g‘ri!")}"
            else "✗  ${if (timedOut) tr("Время вышло", "Time is up", "Vaqt tugadi") else tr("Неверно", "Incorrect", "Noto‘g‘ri")}",
            29f, true
        ))
        r.addView(label(
            if (correct) if (gain > 0) "+$gain ${tr("очков", "points", "ochko")}" else tr("Повторное прохождение: награда уже получена", "Replay: reward already claimed", "Qayta o‘tish: mukofot allaqachon olingan")
            else tr(
                if (timedOut) "Время вышло. Уровень не пройден." else "Уровень не пройден. Следующий пока закрыт.",
                if (timedOut) "Time is up. The level was not completed." else "Level not completed. The next level remains locked.",
                if (timedOut) "Vaqt tugadi. Daraja tugatilmadi." else "Daraja tugatilmadi. Keyingi daraja yopiq."
            ),
            17f, false, muted
        ))
        val ex = ExplanationBank.get(t.id, lang)
        r.addView(card(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("💡 ${tr("Разбор", "Explanation", "Izoh")}", 18f, true))
            addView(label(ex, 16f, false, muted))
        }))
        val bestTimeText = levelBestTime[t.id]?.let { "${it / 1000.0}".trimEnd('0').trimEnd('.') + "s" } ?: "—"
        r.addView(label(
            "${tr("Попыток уровня", "Level attempts", "Daraja urinishlari")}: ${levelAttempts[t.id] ?: 0}  •  " +
            "${tr("Лучший результат", "Best result", "Eng yaxshi natija")}: ${levelBest[t.id] ?: 0}  •  " +
            "${tr("Лучшее время", "Best time", "Eng yaxshi vaqt")}: $bestTimeText",
            14f, false, muted
        ))
        if (correct && level < 100) {
            val chapterFinished = t.id % 10 == 0
            if (chapterFinished) {
                sfx(R.raw.sfx_chapter_complete)
                sfx(R.raw.sfx_unlock)
                r.addView(label(
                    tr("ГЛАВА ЗАВЕРШЕНА — следующая глава открыта!", "CHAPTER COMPLETE — the next chapter is unlocked!", "BOB YAKUNLANDI — keyingi bob ochildi!"),
                    18f, true
                ))
                val avg = chapterAverageTime(t.chapter)?.let { "${it / 1000.0}".trimEnd('0').trimEnd('.') + "s" } ?: "—"
                val chapterAttempts = ((t.chapter - 1) * 10 + 1..t.chapter * 10).sumOf { levelAttempts[it] ?: 0 }
                val chapterCorrect = ((t.chapter - 1) * 10 + 1..t.chapter * 10).sumOf { levelCorrectAttempts[it] ?: 0 }
                val chapterAccuracy = if (chapterAttempts == 0) 0 else (chapterCorrect * 100 / chapterAttempts)
                r.addView(label("${tr("Пройдено", "Completed", "Bajarilgan")}: 10/10", 16f, true))
                r.addView(label("${tr("Точность главы", "Chapter accuracy", "Bob aniqligi")}: $chapterAccuracy%", 15f, false, muted))
                r.addView(label("${tr("Лучшая серия", "Best streak", "Eng yaxshi seriya")}: $bestStreak", 15f, false, muted))
                r.addView(label(
                    "${tr("Среднее лучшее время главы", "Chapter average best time", "Bobning o‘rtacha eng yaxshi vaqti")}: $avg",
                    15f, false, muted
                ))
                r.addView(button(tr("Открыть следующую главу →", "Open next chapter →", "Keyingi bobni ochish →"), true).also { b ->
                    b.setOnClickListener { chapters() }
                })
            } else {
                sfx(R.raw.sfx_level_complete)
                r.addView(button(tr("Следующий уровень →", "Next level →", "Keyingi daraja →"), true).also { b ->
                    b.setOnClickListener { repository.getTask(level + 1)?.let { task(it) } }
                })
            }
        } else if (level >= 100) {
            sfx(R.raw.sfx_final_victory)
            r.addView(button(tr("Результаты", "Results", "Natijalar"), true).also { it.setOnClickListener { stats() } })
        } else {
            r.addView(button(tr("Повторить", "Retry", "Qayta urinish"), true).also { it.setOnClickListener { task(t) } })
        }
        r.addView(button("⌂  ${tr("Главное меню", "Home", "Bosh menyu")}").also { it.setOnClickListener { home() } })
        show(r, "result")
    }

    private fun profile() {
        val r = base()
        r.addView(label(tr("ПРОФИЛЬ", "PROFILE", "PROFIL"), 28f, true))
        r.addView(card(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(label("👤", 52f, true).apply { gravity = Gravity.CENTER })
            addView(label(nickname, 25f, true).apply { gravity = Gravity.CENTER })
            addView(label(
                tr("Профиль хранится только на этом устройстве.", "Your profile is stored only on this device.", "Profilingiz faqat shu qurilmada saqlanadi."),
                14f, false, muted
            ).apply { gravity = Gravity.CENTER })
        }))
        r.addView(label("${tr("Пройдено", "Completed", "Bajarilgan")}: $completed / 100", 17f))
        r.addView(label("⭐ XP: $xp", 17f))
        r.addView(label("🏆 ${tr("Очки", "Score", "Ochko")}: $score", 17f))
        r.addView(label("🔥 ${tr("Лучшая серия", "Best streak", "Eng yaxshi seriya")}: $bestStreak", 17f))
        r.addView(button("✎  ${tr("Изменить ник", "Change nickname", "Nikni o‘zgartirish")}").also { it.setOnClickListener { editNickname { profile() } } })
        r.addView(button("⚙  ${tr("Настройки", "Settings", "Sozlamalar")}").also { it.setOnClickListener { settings() } })
        r.addView(button("← ${tr("Назад", "Back", "Orqaga")}").also { it.setOnClickListener { home() } })
        show(r, "profile")
    }

    private fun editNickname(afterSave: () -> Unit) {
        val input = EditText(this).apply {
            setText(nickname)
            setSelection(text.length)
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(20))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            hint = tr("Введите новый ник", "Enter a new nickname", "Yangi nikni kiriting")
        }
        AlertDialog.Builder(this)
            .setTitle(tr("Изменить ник", "Change nickname", "Nikni o‘zgartirish"))
            .setView(input)
            .setNegativeButton(tr("Отмена", "Cancel", "Bekor qilish"), null)
            .setPositiveButton(tr("Сохранить", "Save", "Saqlash")) { _, _ ->
                val value = input.text.toString().trim().replace(Regex("\\s+"), " ")
                if (value.length >= 2) {
                    nickname = value.take(20)
                    prefs.edit().putString("nickname", nickname).commit()
                    afterSave()
                }
            }.show()
    }

    private fun stats() {
        val r = base()
        r.addView(label(tr("СТАТИСТИКА", "STATISTICS", "STATISTIKA"), 28f, true))
        val accuracy = if (attempts == 0) 0 else (correctAnswers * 100 / attempts)
        val chapterLines = (1..10).map { ch ->
            val start = (ch - 1) * 10 + 1
            val done = (0 until 10).count { levelCorrect.contains(start + it) }
            "${tr("Глава", "Chapter", "Bob")} $ch: $done/10${if (done == 10) " ✓" else if (ch > (level / 10) + 1) " 🔒" else ""}"
        }
        listOf(
            "${tr("УРОВЕНЬ", "LEVEL", "DARAJA")} $level / 100",
            "⭐ XP: $xp",
            "🏆 ${tr("Очки", "Score", "Ochko")}: $score",
            "🔥 ${tr("Лучшая серия", "Best streak", "Eng yaxshi seriya")}: $bestStreak",
            "✓ ${tr("Пройдено", "Completed", "Bajarilgan")}: $completed / 100",
            "🎯 ${tr("Попытки", "Attempts", "Urinishlar")}: $attempts",
            "✓ ${tr("Правильных ответов", "Correct answers", "To‘g‘ri javoblar")}: $correctAnswers",
            "📈 ${tr("Точность", "Accuracy", "Aniqlik")}: $accuracy%"
        ).forEach { r.addView(label(it, 17f)) }
        r.addView(label(tr("Прогресс по главам", "Chapter progress", "Boblar bo‘yicha progress"), 19f, true))
        chapterLines.forEach { r.addView(label(it, 15f, false, muted)) }
        r.addView(button("← ${tr("Назад", "Back", "Orqaga")}").also { it.setOnClickListener { home() } })
        show(r, "stats")
    }

    private fun achievements() {
        val r = base()
        r.addView(label(tr("ДОСТИЖЕНИЯ", "ACHIEVEMENTS", "YUTUQLAR"), 28f, true))
        val items = listOf(
            "first" to tr("Первый шаг — пройти 1 уровень", "First step — complete 1 level", "Birinchi qadam — 1 darajani tugatish"),
            "chapter1" to tr("Фокус — завершить главу 1", "Focus — finish chapter 1", "Fokus — 1-bobni tugatish"),
            "chapter2" to tr("Память — завершить главу 2", "Memory — finish chapter 2", "Xotira — 2-bobni tugatish"),
            "half" to tr("Аналитик — завершить 50 уровней", "Analyst — complete 50 levels", "Tahlilchi — 50 darajani tugatish"),
            "complete" to tr("Исследователь — завершить 100 уровней", "Researcher — complete all 100 levels", "Tadqiqotchi — 100 darajani tugatish"),
            "streak5" to tr("Серия x5 — пять правильных подряд", "5-streak — five correct in a row", "5-seriya — ketma-ket beshta to‘g‘ri"),
            "streak10" to tr("Серия x10 — десять правильных подряд", "10-streak — ten correct in a row", "10-seriya — ketma-ket o‘nta to‘g‘ri"),
            "accurate50" to tr("Точный ум — 50 правильных ответов", "Accurate mind — 50 correct answers", "Aniq aql — 50 ta to‘g‘ri javob"),
            "noMistakes" to tr("Без ошибок — все попытки успешны", "No mistakes — every attempt succeeded", "Xatosiz — barcha urinishlar muvaffaqiyatli"),
        )
        items.forEach { (key, title) -> r.addView(label((if (unlockedAchievements.contains(key)) "✓ " else "🔒 ") + title, 17f)) }
        if (unlockedAchievements.contains("complete")) {
            r.addView(label("✓ ${tr("Протокол завершён — 100/100", "Protocol complete — 100/100", "Protokol tugadi — 100/100")}", 17f, true))
        }
        r.addView(button("← ${tr("Назад", "Back", "Orqaga")}").also { it.setOnClickListener { home() } })
        show(r, "achievements")
    }

    private fun settings() {
        val r = base()
        r.addView(label(tr("НАСТРОЙКИ", "SETTINGS", "SOZLAMALAR"), 28f, true))
        r.addView(label("${tr("Профиль", "Profile", "Profil")}: $nickname", 18f, true))
        r.addView(button("👤  ${tr("Открыть профиль", "Open profile", "Profilni ochish")}").also { it.setOnClickListener { profile() } })
        r.addView(button("✎  ${tr("Изменить ник", "Change nickname", "Nikni o‘zgartirish")}").also { it.setOnClickListener { editNickname { settings() } } })
        r.addView(button("🌐  ${tr("Русский", "English", "O‘zbekcha")}").also { it.setOnClickListener {
            lang = when (lang) { "ru" -> "en"; "en" -> "uz"; else -> "ru" }
            save(); settings()
        } })
        r.addView(button("♪  ${tr("Интеллектуальная музыка: ", "Intelligent music: ", "Intellektual musiqa: ")}${if (prefs.getBoolean("music", true)) tr("вкл.", "on", "yoq.") else tr("выкл.", "off", "o‘ch.")}").also { it.setOnClickListener {
            val enabled = !prefs.getBoolean("music", true)
            prefs.edit().putBoolean("music", enabled).apply()
            save()
            audio.setMusicEnabled(enabled)
            settings()
        } })
        r.addView(label("${tr("Громкость музыки", "Music volume", "Musiqa ovozi")}: ${(musicVolume * 100).toInt()}%", 15f, false, muted))
        r.addView(SeekBar(this).apply {
            max = 100
            progress = (musicVolume * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { if (fromUser) setMusicVolume(value) }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) { settings() }
            })
        })
        r.addView(button("🔊  ${tr("Звуковые эффекты: ", "Sound effects: ", "Ovozli effektlar: ")}${if (prefs.getBoolean("sfx", true)) tr("вкл.", "on", "yoq.") else tr("выкл.", "off", "o‘ch.")}").also { it.setOnClickListener {
            prefs.edit().putBoolean("sfx", !prefs.getBoolean("sfx", true)).apply()
            save()
            settings()
        } })
        r.addView(label("${tr("Громкость эффектов", "SFX volume", "Effektlar ovozi")}: ${(sfxVolume * 100).toInt()}%", 15f, false, muted))
        r.addView(SeekBar(this).apply {
            max = 100
            progress = (sfxVolume * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { if (fromUser) setSfxVolume(value) }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) { settings() }
            })
        })
        r.addView(label(
            tr("Полностью офлайн. Интернет и аккаунт не требуются. Звуки и музыка работают локально.", "Fully offline. No internet or account is required. Sounds and music are local.", "To‘liq oflayn. Internet va akkaunt talab qilinmaydi. Tovush va musiqa lokal ishlaydi."),
            15f, false, muted
        ))
        r.addView(button("↻  ${tr("Сбросить прогресс", "Reset progress", "Progressni tiklash")}").also { b ->
            b.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle(tr("Сбросить прогресс?", "Reset progress?", "Progress tiklansinmi?"))
                    .setMessage(tr("Все локальные результаты и достижения будут удалены.", "All local results and achievements will be deleted.", "Barcha lokal natijalar va yutuqlar o‘chiriladi."))
                    .setNegativeButton(tr("Отмена", "Cancel", "Bekor qilish"), null)
                    .setPositiveButton(tr("Сбросить", "Reset", "Tiklash")) { _, _ ->
                        val age = prefs.getBoolean("age_confirmed", false)
                        val savedNickname = nickname
                        val savedLang = lang
                        val savedMusic = prefs.getBoolean("music", true)
                        val savedSfx = prefs.getBoolean("sfx", true)
                        val savedMusicVolume = prefs.getInt("music_volume", 16)
                        val savedSfxVolume = prefs.getInt("sfx_volume", 65)
                        prefs.edit().clear()
                            .putInt("save_schema", saveSchema)
                            .putBoolean("age_confirmed", age)
                            .putString("nickname", savedNickname)
                            .putString("lang", savedLang)
                            .putBoolean("music", savedMusic)
                            .putBoolean("sfx", savedSfx)
                            .putInt("music_volume", savedMusicVolume)
                            .putInt("sfx_volume", savedSfxVolume)
                            .commit()
                        load()
                        home()
                    }.show()
            }
        })
        r.addView(button("← ${tr("Назад", "Back", "Orqaga")}").also { it.setOnClickListener { home() } })
        show(r, "settings")
    }
}
