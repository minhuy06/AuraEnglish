package com.example.auraenglish.dashboard.ui

import android.content.Intent
import android.os.Bundle
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.admin.repository.AdminCourseRepository
import com.example.auraenglish.dashboard.adapter.DashboardCourseAdapter
import com.example.auraenglish.dashboard.adapter.DashboardSectionAdapter
import com.example.auraenglish.dashboard.data.CourseFilter
import com.example.auraenglish.dashboard.data.DashCourse
import com.example.auraenglish.databinding.ActivityDashboardCategoryBinding
import com.example.auraenglish.grammar.repository.GrammarRepository
import com.example.auraenglish.grammar.ui.GrammarQuizActivity
import com.example.auraenglish.listening.adapter.ListeningExamAdapter
import com.example.auraenglish.listening.data.ListeningExam
import com.example.auraenglish.listening.data.ListeningFirestoreRepository
import com.example.auraenglish.listening.data.ListeningSession
import com.example.auraenglish.listening.ui.ListeningExamListActivity
import com.example.auraenglish.listening.ui.ListeningQuestionActivity
import com.example.auraenglish.practice.adapter.PracticeExamAdapter
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.recommendation.CefrRecommendationHelper
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.practice.data.PracticeExam
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticeSession
import com.google.firebase.firestore.ListenerRegistration
import com.example.auraenglish.practice.helper.PracticeNavHelper
import com.example.auraenglish.practice.helper.PracticeTab
import com.example.auraenglish.vocab.ui.FlashcardStudyActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// Danh mục: khóa học + đề practice + luyện nghe
class DashboardCategoryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FILTER = "extra_course_filter"
    }

    private lateinit var binding: ActivityDashboardCategoryBinding
    private lateinit var courseAdapter: DashboardCourseAdapter
    private lateinit var examAdapter: PracticeExamAdapter
    private lateinit var listenAdapter: ListeningExamAdapter
    private lateinit var examHeaderAdapter: DashboardSectionAdapter
    private lateinit var listenHeaderAdapter: DashboardSectionAdapter
    private lateinit var listAdapter: ConcatAdapter
    private val practiceRepository = PracticeFirestoreRepository()
    private val listeningRepository = ListeningFirestoreRepository()
    private val grammarRepository = GrammarRepository()
    private val adminCourseRepository by lazy { AdminCourseRepository(this) }
    private var practiceExams: List<PracticeExam> = emptyList()
    private var practiceLoaded = false
    private var practiceListener: ListenerRegistration? = null
    private var listeningExams: List<ListeningExam> = emptyList()
    private var listeningListener: ListenerRegistration? = null
    private var vocabCourses: List<DashCourse> = emptyList()
    private var grammarCourses: List<DashCourse> = emptyList()
    private var filter = CourseFilter.ALL
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDashboardCategoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        filter = runCatching {
            CourseFilter.valueOf(intent.getStringExtra(EXTRA_FILTER) ?: CourseFilter.ALL.name)
        }.getOrDefault(CourseFilter.ALL)

        courseAdapter = DashboardCourseAdapter { course ->
            when {
                course.filter == CourseFilter.GRAMMAR -> {
                    startActivity(
                        Intent(this, GrammarQuizActivity::class.java)
                            .putExtra(GrammarQuizActivity.EXTRA_EXAM_ID, course.id)
                    )
                }
                course.iconRes == R.drawable.ic_dash_listen -> {
                    startActivity(Intent(this, ListeningExamListActivity::class.java))
                }
                course.filter == CourseFilter.VOCAB -> {
                    val topicId = course.id.ifBlank { "t_office" }
                    startActivity(
                        Intent(this, FlashcardStudyActivity::class.java)
                            .putExtra(FlashcardStudyActivity.EXTRA_TOPIC_ID, topicId)
                            .putExtra(FlashcardStudyActivity.EXTRA_TITLE, course.title)
                    )
                }
            }
        }
        examHeaderAdapter = DashboardSectionAdapter()
        listenHeaderAdapter = DashboardSectionAdapter()
        examAdapter = PracticeExamAdapter { exam -> openExam(exam) }
        listenAdapter = ListeningExamAdapter { exam ->
            lifecycleScope.launch {
                val result = listeningRepository.loadExam(exam.id)
                result.onSuccess {
                    startActivity(
                        Intent(this@DashboardCategoryActivity, ListeningQuestionActivity::class.java)
                            .putExtra(ListeningSession.EXTRA_EXAM_ID, exam.id)
                    )
                }.onFailure { err ->
                    Toast.makeText(
                        this@DashboardCategoryActivity,
                        err.message ?: "Không mở được bài nghe",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        listAdapter = ConcatAdapter(
            courseAdapter,
            examHeaderAdapter,
            examAdapter,
            listenHeaderAdapter,
            listenAdapter
        )
        binding.courseList.layoutManager = LinearLayoutManager(this)
        binding.courseList.adapter = listAdapter

        PracticeNavHelper.bind(this, binding.bottomNavInclude, PracticeTab.PRACTICE)

        val chips = listOf(
            binding.chipAll to CourseFilter.ALL,
            binding.chipVocab to CourseFilter.VOCAB,
            binding.chipGrammar to CourseFilter.GRAMMAR,
            binding.chipExam to CourseFilter.EXAM,
            binding.chipListen to CourseFilter.LISTEN
        )
        chips.forEach { (chip, value) ->
            chip.setOnClickListener {
                filter = value
                selectChip(chip, chips.map { it.first })
                refresh(animate = true)
            }
        }

        binding.etSearch.doAfterTextChanged {
            query = it?.toString().orEmpty().trim()
            refresh(animate = true)
        }

        val initialChip = chips.firstOrNull { it.second == filter }?.first ?: binding.chipAll
        selectChip(initialChip, chips.map { it.first })
        observePracticeExams()
        observeListeningExams()
        loadVocabCourses()
        loadGrammarCourses()
        syncUserCefrFromFirestore()
        refresh(animate = false)
    }

    private fun syncUserCefrFromFirestore() {
        val session = SessionManager(this)
        val uid = FirebaseProvider.currentUid() ?: session.getUid() ?: return
        lifecycleScope.launch {
            try {
                val doc = FirebaseProvider.db.collection(FirestoreCollections.USERS).document(uid).get().await()
                val level = doc.getString("cefrLevel").orEmpty().trim().uppercase()
                if (level.isNotBlank() && level != session.getCefrLevel()) {
                    session.saveCefrLevel(level)
                    refresh(animate = false)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun observePracticeExams() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        practiceListener = practiceRepository.observePracticeExams(
            uid = uid,
            onUpdate = { exams ->
                practiceLoaded = true
                practiceExams = exams
                if (filter == CourseFilter.ALL || filter == CourseFilter.EXAM) {
                    refresh(animate = false)
                }
            },
            onError = { error ->
                Toast.makeText(
                    this,
                    error.message ?: "Không tải được đề miễn phí",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    override fun onResume() {
        super.onResume()
        loadVocabCourses()
        loadGrammarCourses()
        if (filter == CourseFilter.ALL || filter == CourseFilter.EXAM || filter == CourseFilter.LISTEN) {
            refresh(animate = false)
        }
    }

    private fun loadVocabCourses() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            adminCourseRepository.loadPublishedVocabCourses(uid).onSuccess { summaries ->
                vocabCourses = summaries.map { summary ->
                    DashCourse(
                        title = summary.title,
                        topics = 0,
                        lessons = summary.wordCount,
                        done = summary.learnedCount,
                        total = summary.wordCount,
                        filter = CourseFilter.VOCAB,
                        accentRes = R.drawable.bg_dash_skill_vocab,
                        iconRes = R.drawable.ic_dash_vocab,
                        doneLabel = false,
                        id = summary.id,
                        cefrLevel = summary.cefrLevel
                    )
                }
                if (filter == CourseFilter.ALL || filter == CourseFilter.VOCAB) {
                    refresh(animate = false)
                }
            }
        }
    }

    private fun loadGrammarCourses() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            grammarRepository.loadGrammarCourseSummaries(uid).onSuccess { summaries ->
                grammarCourses = summaries.map { summary ->
                    DashCourse(
                        title = summary.title,
                        topics = 0,
                        lessons = summary.questionCount,
                        done = summary.bestScore,
                        total = summary.questionCount,
                        filter = CourseFilter.GRAMMAR,
                        accentRes = R.drawable.bg_dash_skill_grammar,
                        iconRes = R.drawable.ic_dash_grammar,
                        doneLabel = true,
                        id = summary.id,
                        cefrLevel = summary.level
                    )
                }
                if (filter == CourseFilter.ALL || filter == CourseFilter.GRAMMAR) {
                    refresh(animate = false)
                }
            }
        }
    }

    private fun openExam(exam: PracticeExam) {
        PracticeSession.currentExamId = exam.id
        startActivity(
            Intent(this, com.example.auraenglish.practice.ui.PracticeSubExamListActivity::class.java)
                .putExtra(PracticeSession.EXTRA_SET_ID, exam.id)
                .putExtra(PracticeSession.EXTRA_EXAM_ID, exam.id)
                .putExtra(
                    com.example.auraenglish.practice.ui.PracticeSubExamListActivity.EXTRA_SET_TITLE,
                    exam.title
                )
        )
    }

    private fun observeListeningExams() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        listeningListener = listeningRepository.observeListeningExams(
            uid = uid,
            onUpdate = { exams ->
                listeningExams = exams
                if (filter == CourseFilter.LISTEN || filter == CourseFilter.ALL) {
                    refresh(animate = false)
                }
            },
            onError = { }
        )
    }

    private fun filteredExams(): List<PracticeExam> {
        val source = if (practiceLoaded) practiceExams else emptyList()
        return source.filter { exam ->
            if (query.isBlank()) true
            else {
                val q = query.lowercase()
                exam.title.lowercase().contains(q) || exam.meta.lowercase().contains(q)
            }
        }
    }

    private fun filteredListen() = listeningExams.filter { exam ->
        if (query.isBlank()) true
        else {
            val q = query.lowercase()
            exam.title.lowercase().contains(q) || exam.index.lowercase().contains(q)
        }
    }

    private fun refresh(animate: Boolean) {
        val showCourses = filter != CourseFilter.EXAM && filter != CourseFilter.LISTEN
        val showExams = filter == CourseFilter.ALL || filter == CourseFilter.EXAM
        val showListen = filter == CourseFilter.ALL || filter == CourseFilter.LISTEN

        val userCefr = SessionManager(this).getCefrLevel()
        val courses = if (showCourses) {
            val realVocab = if (filter == CourseFilter.ALL || filter == CourseFilter.VOCAB) {
                vocabCourses.filter { item ->
                    query.isBlank() || item.title.contains(query, ignoreCase = true)
                }
            } else {
                emptyList()
            }
            val realGrammar = if (filter == CourseFilter.ALL || filter == CourseFilter.GRAMMAR) {
                grammarCourses.filter { item ->
                    query.isBlank() || item.title.contains(query, ignoreCase = true)
                }
            } else {
                emptyList()
            }
            CefrRecommendationHelper.filterAndSort(realVocab + realGrammar, userCefr) {
                CefrRecommendationHelper.resolveLevel(it.cefrLevel, it.title)
            }
        } else {
            emptyList()
        }
        val exams = if (showExams) filteredExams() else emptyList()
        val lessons = if (showListen) {
            CefrRecommendationHelper.filterAndSort(filteredListen(), userCefr) {
                CefrRecommendationHelper.resolveLevel(it.cefrLevel, "${it.title} ${it.meta}")
            }
        } else {
            emptyList()
        }

        binding.etSearch.hint = when (filter) {
            CourseFilter.EXAM -> getString(R.string.practice_search_hint_exam)
            CourseFilter.LISTEN -> getString(R.string.listen_title)
            CourseFilter.ALL -> getString(R.string.dash_search_all)
            else -> getString(R.string.dash_search_courses)
        }

        courseAdapter.submitList(courses.toList())
        examHeaderAdapter.setTitle(
            if (exams.isEmpty() || filter == CourseFilter.EXAM) "" else getString(R.string.dash_section_exams)
        )
        examAdapter.submitList(exams.toList())
        listenHeaderAdapter.setTitle(
            if (lessons.isEmpty() || filter == CourseFilter.LISTEN) "" else getString(R.string.dash_section_listen)
        )
        listenAdapter.submitList(lessons.toList())

        val itemCount = courses.size + exams.size + lessons.size

        val empty = itemCount == 0
        binding.emptyState.isVisible = empty
        binding.courseList.isVisible = !empty
        binding.tvEmptyTip.text = when {
            query.isNotBlank() -> getString(R.string.dash_empty_tip)
            filter == CourseFilter.EXAM || filter == CourseFilter.LISTEN ->
                getString(R.string.dash_empty_tip)
            else -> getString(R.string.dash_empty_library_tip)
        }

        if (animate && !empty) {
            binding.courseList.alpha = 0f
            binding.courseList.translationY = 16f
            binding.courseList.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(240)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    override fun onDestroy() {
        practiceListener?.remove()
        listeningListener?.remove()
        super.onDestroy()
    }

    private fun selectChip(selected: TextView, all: List<TextView>) {
        all.forEach { chip ->
            val active = chip == selected
            chip.setBackgroundResource(
                if (active) R.drawable.bg_dash_chip_active else R.drawable.bg_dash_chip_idle
            )
            chip.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (active) R.color.white else R.color.dash_primary
                )
            )
            chip.setTypeface(
                null,
                if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
            )
        }
    }
}
