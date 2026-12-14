package com.example.auraenglish.dashboard.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.auraenglish.R
import com.example.auraenglish.auth.utils.AccountLockWatcher
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.progress.StudyProgress
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.databinding.ActivityDashboardHomeBinding
import com.example.auraenglish.dashboard.data.CourseFilter
import com.example.auraenglish.goal.data.QuestionType
import com.example.auraenglish.goal.repository.GoalRepository
import com.example.auraenglish.listening.ui.ListeningExamListActivity
import com.example.auraenglish.practice.helper.PracticeNavHelper
import com.example.auraenglish.practice.helper.PracticeTab
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.room.ui.RoomHubActivity
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// Trang chủ học viên — hero, tuần, skill cards
class DashboardHomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDashboardHomeBinding
    private val accountLockWatcher by lazy { AccountLockWatcher(this) }
    private val goalRepository = GoalRepository()
    private var suggestedSkill: QuestionType? = null

    override fun onStart() {
        super.onStart()
        accountLockWatcher.start()
    }

    override fun onResume() {
        super.onResume()
        loadAccountProgress()
        loadPersonalizedSuggestion()
    }

    override fun onStop() {
        super.onStop()
        accountLockWatcher.stop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDashboardHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        PracticeNavHelper.bind(this, binding.bottomNavInclude, PracticeTab.HOME)
        bindHeroSuggestion()

        binding.btnCart.setOnClickDebounced {
            startActivity(Intent(this, DashboardStoreActivity::class.java))
        }
        binding.heroInclude.btnHeroCta.setOnClickDebounced { openSuggested() }
        binding.heroInclude.heroCard.setOnClickDebounced { openSuggested() }
        binding.continueCard.setOnClickDebounced { openCategory() }
        binding.roomExamCard.setOnClickDebounced {
            startActivity(Intent(this, RoomHubActivity::class.java))
        }
        binding.skillVocab.setOnClickDebounced { openCategory(CourseFilter.VOCAB) }
        binding.skillGrammar.setOnClickDebounced { openCategory(CourseFilter.GRAMMAR) }
        binding.skillExam.setOnClickDebounced { openCategory(CourseFilter.EXAM) }
        binding.skillListen.setOnClickDebounced {
            startActivity(
                Intent(this, com.example.auraenglish.listening.ui.ListeningExamListActivity::class.java)
            )
        }
    }

    private fun loadAccountProgress() {
        val uid = FirebaseProvider.currentUid()
        if (uid.isNullOrBlank()) {
            bindAccountProgress(null)
            return
        }
        lifecycleScope.launch {
            val doc = runCatching {
                FirebaseProvider.db.collection(FirestoreCollections.USERS)
                    .document(uid)
                    .get()
                    .await()
            }.getOrNull()
            bindAccountProgress(doc?.takeIf { it.exists() })
        }
    }

    private fun bindAccountProgress(doc: DocumentSnapshot?) {
        val name = doc?.getString("fullName")?.takeIf { it.isNotBlank() }
            ?: doc?.getString("username")?.takeIf { it.isNotBlank() }
            ?: "Học viên"
        binding.tvUserName.text = name
        binding.tvAvatarInitials.text = initials(name)

        val goal = (doc?.getLong("dailyLessons") ?: 5L).toInt().coerceAtLeast(1)
        val done = StudyProgress.lessonsToday(
            doc?.getString(StudyProgress.FIELD_STUDY_DAY_KEY).orEmpty(),
            (doc?.getLong(StudyProgress.FIELD_STUDY_DAY_COUNT) ?: 0L).toInt()
        )
        val percent = ((done * 100) / goal).coerceIn(0, 100)
        binding.goalProgress.progress = percent
        binding.tvDailyPercent.text = getString(R.string.dash_daily_percent_fmt, percent)
        binding.tvDailyProgress.text = getString(R.string.dash_daily_progress_fmt, done, goal)

        val streak = StudyProgress.visibleStreak(
            (doc?.getLong("streakDays") ?: 0L).toInt(),
            doc?.getString("lastStudyDate").orEmpty()
        )
        binding.tvStreak.text = if (streak > 0) {
            getString(R.string.dash_streak_fmt, streak)
        } else {
            getString(R.string.dash_streak)
        }

        val xp = (doc?.getLong("totalPoints") ?: 0L).toInt()
        binding.tvContinueMeta.text = getString(R.string.dash_continue_xp_fmt, xp)

        val vocab = (doc?.getLong(StudyProgress.FIELD_PROGRESS_VOCAB) ?: 0L).toInt()
        val grammar = (doc?.getLong(StudyProgress.FIELD_PROGRESS_GRAMMAR) ?: 0L).toInt()
        val toeic = (doc?.getLong(StudyProgress.FIELD_PROGRESS_TOEIC) ?: 0L).toInt()
        val listen = (doc?.getLong(StudyProgress.FIELD_PROGRESS_LISTEN) ?: 0L).toInt()
        binding.tvSkillVocabMeta.text = getString(R.string.dash_skill_done_fmt, vocab)
        binding.tvSkillGrammarMeta.text = getString(R.string.dash_skill_done_fmt, grammar)
        binding.tvSkillExamMeta.text = getString(R.string.dash_skill_done_fmt, toeic)
        binding.tvSkillListenMeta.text = getString(R.string.dash_skill_done_fmt, listen)
        animateBar(binding.skillVocabProgress, StudyProgress.skillRatio(vocab))
        animateBar(binding.skillGrammarProgress, StudyProgress.skillRatio(grammar))
        animateBar(binding.skillExamProgress, StudyProgress.skillRatio(toeic))
        animateBar(binding.skillListenProgress, StudyProgress.skillRatio(listen))
        bindWeek(doc)
    }

    private fun bindWeek(doc: DocumentSnapshot?) {
        val today = StudyProgress.today()
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val studied = (doc?.get(StudyProgress.FIELD_STUDIED_DAYS) as? List<*>)
            .orEmpty()
            .mapNotNull { it as? String }
            .toSet()
        val days = listOf(
            binding.weekStrip.dayMon,
            binding.weekStrip.dayTue,
            binding.weekStrip.dayWed,
            binding.weekStrip.dayThu,
            binding.weekStrip.dayFri,
            binding.weekStrip.daySat,
            binding.weekStrip.daySun
        )
        days.forEachIndexed { index, view ->
            val date = monday.plusDays(index.toLong())
            val done = date.toString() in studied
            val isToday = date == today
            when {
                done -> {
                    view.setBackgroundResource(R.drawable.bg_dash_week_done)
                    view.setTextColor(Color.WHITE)
                }
                isToday -> {
                    view.setBackgroundResource(R.drawable.bg_dash_week_today)
                    view.setTextColor(ContextCompat.getColor(this, R.color.dash_primary))
                }
                else -> {
                    view.setBackgroundResource(R.drawable.bg_dash_week_idle)
                    view.setTextColor(ContextCompat.getColor(this, R.color.dash_text_secondary))
                }
            }
        }
    }

    private fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}".uppercase()
            parts.size == 1 -> parts.first().take(2).uppercase()
            else -> "HV"
        }
    }

    private fun bindHeroSuggestion() {
        val cefr = SessionManager(this).getCefrLevel()
        binding.heroInclude.tvHeroSuggest.text = if (cefr.isNotBlank()) {
            "Trình độ $cefr · Đề xuất bài học phù hợp cho bạn"
        } else {
            "Gợi ý: luyện đề TOEIC miễn phí trong kho đề"
        }
    }

    private fun loadPersonalizedSuggestion() {
        val session = SessionManager(this)
        val uid = FirebaseProvider.currentUid() ?: session.getUid() ?: return
        lifecycleScope.launch {
            goalRepository.fetchLatestAssessment(uid).onSuccess { summary ->
                if (summary != null) {
                    session.saveCefrLevel(summary.cefrCode)
                    val topLesson = summary.recommendedLessons.firstOrNull()
                    suggestedSkill = topLesson?.skill
                    binding.heroInclude.tvHeroSuggest.text = if (topLesson != null) {
                        "Trình độ ${summary.cefrCode} · Đề xuất: ${topLesson.title}"
                    } else {
                        "Trình độ ${summary.cefrCode} · ${summary.recommendedRoadmap}"
                    }
                }
            }
        }
    }

    private fun openSuggested() {
        when (suggestedSkill) {
            QuestionType.LISTENING -> startActivity(Intent(this, ListeningExamListActivity::class.java))
            QuestionType.VOCAB -> openCategory(CourseFilter.VOCAB)
            QuestionType.GRAMMAR -> openCategory(CourseFilter.GRAMMAR)
            QuestionType.READING -> openCategory(CourseFilter.EXAM)
            null -> openCategory(CourseFilter.EXAM)
        }
    }

    private fun animateBar(bar: View, ratio: Float) {
        bar.post {
            val parentW = (bar.parent as View).width
            val target = (parentW * ratio).toInt().coerceAtLeast(0)
            ValueAnimator.ofInt(0, target).apply {
                duration = 520
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    bar.layoutParams = bar.layoutParams.apply { width = it.animatedValue as Int }
                    bar.requestLayout()
                }
                start()
            }
        }
    }

    private fun openCategory(filter: CourseFilter = CourseFilter.ALL) {
        startActivity(
            Intent(this, DashboardCategoryActivity::class.java)
                .putExtra(DashboardCategoryActivity.EXTRA_FILTER, filter.name)
        )
    }
}
