package com.example.auraenglish.dashboard.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.auraenglish.auth.utils.AccountLockWatcher
import com.example.auraenglish.core.firebase.FirebaseProvider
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
import kotlinx.coroutines.launch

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
        animateSkillBars()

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

    private fun animateSkillBars() {
        animateBar(binding.skillVocabProgress, 0.42f)
        animateBar(binding.skillGrammarProgress, 0.78f)
        animateBar(binding.skillExamProgress, 0.35f)
        animateBar(binding.skillListenProgress, 0.18f)
    }

    private fun animateBar(bar: View, ratio: Float) {
        bar.post {
            val parentW = (bar.parent as View).width
            val target = (parentW * ratio).toInt().coerceAtLeast(8)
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
