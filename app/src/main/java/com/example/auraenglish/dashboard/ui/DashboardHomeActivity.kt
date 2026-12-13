package com.example.auraenglish.dashboard.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.example.auraenglish.R
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.dashboard.data.CourseFilter
import com.example.auraenglish.dashboard.data.DashboardHomeRepository
import com.example.auraenglish.dashboard.data.HomeDashboardSnapshot
import com.example.auraenglish.databinding.ActivityDashboardHomeBinding
import com.example.auraenglish.listening.ui.ListeningExamListActivity
import com.example.auraenglish.practice.helper.PracticeNavHelper
import com.example.auraenglish.practice.helper.PracticeTab
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.room.ui.RoomHubActivity
import kotlinx.coroutines.launch
import java.util.Calendar

// Trang chủ học viên — streak, mục tiêu ngày, khóa đang học từ Firestore
class DashboardHomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDashboardHomeBinding
    private val homeRepository = DashboardHomeRepository()
    private var snapshot = HomeDashboardSnapshot()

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

        binding.btnCart.setOnClickDebounced {
            startActivity(Intent(this, DashboardStoreActivity::class.java))
        }
        binding.heroInclude.btnHeroCta.setOnClickDebounced { openSuggested() }
        binding.heroInclude.heroCard.setOnClickDebounced { openSuggested() }
        binding.continueCard.setOnClickDebounced {
            val course = snapshot.continueCourse
            if (course == null) openCategory()
            else openCategory(course.filter)
        }
        binding.roomExamCard.setOnClickDebounced {
            startActivity(Intent(this, RoomHubActivity::class.java))
        }
        binding.skillVocab.setOnClickDebounced { openCategory(CourseFilter.VOCAB) }
        binding.skillGrammar.setOnClickDebounced { openCategory(CourseFilter.GRAMMAR) }
        binding.skillExam.setOnClickDebounced { openCategory(CourseFilter.EXAM) }
        binding.skillListen.setOnClickDebounced {
            startActivity(Intent(this, ListeningExamListActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshHome()
    }

    private fun refreshHome() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            runCatching { homeRepository.loadHome(uid) }
                .onSuccess { data ->
                    snapshot = data
                    bindSnapshot(data)
                }
                .onFailure {
                    Toast.makeText(
                        this@DashboardHomeActivity,
                        it.message ?: "Không tải được trang chủ",
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }
    }

    private fun bindSnapshot(data: HomeDashboardSnapshot) {
        binding.tvUserName.text = data.displayName
        binding.tvAvatarInitials.text = data.initials
        binding.tvDailyPercent.text = getString(R.string.dash_daily_percent, data.dailyPercent)
        binding.goalProgress.progress = data.dailyPercent
        binding.tvDailyProgress.text = getString(
            R.string.dash_daily_progress,
            data.dailyCompleted,
            data.dailyGoal
        )
        binding.tvStreak.text = if (data.streakDays > 0) {
            getString(R.string.dash_streak, data.streakDays)
        } else {
            getString(R.string.dash_streak_zero)
        }
        binding.heroInclude.tvHeroSuggest.text = data.heroSuggest

        val continueCourse = data.continueCourse
        if (continueCourse == null) {
            binding.tvContinueTitle.text = getString(R.string.dash_continue_empty_title)
            binding.tvContinueMeta.text = getString(R.string.dash_continue_empty_meta)
        } else {
            binding.tvContinueTitle.text = continueCourse.title
            binding.tvContinueMeta.text = getString(
                R.string.dash_progress_fmt,
                continueCourse.done,
                continueCourse.total
            )
        }
        binding.continueCard.isVisible = true

        bindWeekStrip(data.weekStudied)
        animateBar(binding.skillVocabProgress, data.skillProgress[CourseFilter.VOCAB] ?: 0f)
        animateBar(binding.skillGrammarProgress, data.skillProgress[CourseFilter.GRAMMAR] ?: 0f)
        animateBar(binding.skillExamProgress, data.skillProgress[CourseFilter.EXAM] ?: 0f)
        animateBar(binding.skillListenProgress, data.skillProgress[CourseFilter.LISTEN] ?: 0f)
    }

    private fun bindWeekStrip(studied: Set<Int>) {
        val today = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        val days = listOf(
            Calendar.MONDAY to binding.weekStrip.dayMon,
            Calendar.TUESDAY to binding.weekStrip.dayTue,
            Calendar.WEDNESDAY to binding.weekStrip.dayWed,
            Calendar.THURSDAY to binding.weekStrip.dayThu,
            Calendar.FRIDAY to binding.weekStrip.dayFri,
            Calendar.SATURDAY to binding.weekStrip.daySat,
            Calendar.SUNDAY to binding.weekStrip.daySun
        )
        days.forEach { (dow, view) ->
            when {
                dow == today -> styleDay(view, R.drawable.bg_dash_week_today, R.color.dash_primary)
                dow in studied -> styleDay(view, R.drawable.bg_dash_week_done, R.color.white)
                else -> styleDay(view, R.drawable.bg_dash_week_idle, R.color.dash_text_secondary)
            }
        }
    }

    private fun styleDay(view: TextView, bg: Int, color: Int) {
        view.setBackgroundResource(bg)
        view.setTextColor(getColor(color))
    }

    private fun openSuggested() {
        val course = snapshot.continueCourse
        if (course != null) openCategory(course.filter)
        else openCategory(CourseFilter.EXAM)
    }

    private fun animateBar(bar: View, ratio: Float) {
        bar.post {
            val parentW = (bar.parent as View).width
            val target = (parentW * ratio.coerceIn(0f, 1f)).toInt().coerceAtLeast(8)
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

    private fun openCategory(filter: CourseFilter = CourseFilter.VOCAB) {
        startActivity(
            Intent(this, DashboardCategoryActivity::class.java)
                .putExtra(DashboardCategoryActivity.EXTRA_FILTER, filter.name)
        )
    }
}
