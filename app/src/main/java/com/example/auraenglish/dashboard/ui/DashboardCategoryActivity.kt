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
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.dashboard.adapter.DashboardCourseAdapter
import com.example.auraenglish.dashboard.adapter.DashboardSectionAdapter
import com.example.auraenglish.dashboard.data.CourseCatalogRepository
import com.example.auraenglish.dashboard.data.CourseFilter
import com.example.auraenglish.dashboard.data.DashCourse
import com.example.auraenglish.dashboard.data.PublishedCourse
import com.example.auraenglish.dashboard.data.StudyProgressRepository
import com.example.auraenglish.databinding.ActivityDashboardCategoryBinding
import com.example.auraenglish.grammar.ui.GrammarQuizActivity
import com.example.auraenglish.listening.adapter.ListeningExamAdapter
import com.example.auraenglish.listening.data.ListeningExam
import com.example.auraenglish.listening.data.ListeningFirestoreRepository
import com.example.auraenglish.listening.data.ListeningSession
import com.example.auraenglish.listening.ui.ListeningExamListActivity
import com.example.auraenglish.listening.ui.ListeningQuestionActivity
import com.example.auraenglish.practice.adapter.PracticeExamAdapter
import com.example.auraenglish.practice.data.PracticeExam
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticeSession
import com.example.auraenglish.practice.helper.PracticeNavHelper
import com.example.auraenglish.practice.helper.PracticeTab
import com.example.auraenglish.vocab.ui.FlashcardStudyActivity
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

// Danh mục: khóa theo chủ đề + cấp độ; luyện đề / nghe tách riêng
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
    private val courseCatalog = CourseCatalogRepository()
    private val studyProgress = StudyProgressRepository()
    private var practiceExams: List<PracticeExam> = emptyList()
    private var practiceLoaded = false
    private var practiceListener: ListenerRegistration? = null
    private var listeningExams: List<ListeningExam> = emptyList()
    private var listeningListener: ListenerRegistration? = null
    private var courseListener: ListenerRegistration? = null
    private var publishedCourses: List<PublishedCourse> = emptyList()
    private var dashCourses: List<DashCourse> = emptyList()
    private var userCefr: String = "A2"
    private var filter = CourseFilter.VOCAB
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
            val raw = intent.getStringExtra(EXTRA_FILTER).orEmpty()
            if (raw == "ALL") CourseFilter.VOCAB
            else CourseFilter.valueOf(raw)
        }.getOrDefault(CourseFilter.VOCAB)

        binding.chipAll.isVisible = false

        courseAdapter = DashboardCourseAdapter { course -> onCourseClick(course) }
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

        val initialChip = chips.firstOrNull { it.second == filter }?.first ?: binding.chipVocab
        selectChip(initialChip, chips.map { it.first })
        observeCourses()
        observePracticeExams()
        observeListeningExams()
        refresh(animate = false)
    }

    private fun onCourseClick(course: DashCourse) {
        if (course.locked) {
            Toast.makeText(
                this,
                course.lockReason.ifBlank {
                    getString(R.string.dash_course_locked, course.cefrLevel)
                },
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            studyProgress.markCourseOpened(uid, course.id, course.lessons)
        }
        when (course.filter) {
            CourseFilter.GRAMMAR ->
                startActivity(Intent(this, GrammarQuizActivity::class.java))
            CourseFilter.VOCAB ->
                startActivity(
                    Intent(this, FlashcardStudyActivity::class.java)
                        .putExtra(FlashcardStudyActivity.EXTRA_TOPIC_ID, course.id)
                        .putExtra(FlashcardStudyActivity.EXTRA_TITLE, course.title)
                )
            CourseFilter.LISTEN ->
                startActivity(Intent(this, ListeningExamListActivity::class.java))
            CourseFilter.EXAM -> openCategoryExams()
        }
    }

    private fun openCategoryExams() {
        // Chip luyện đề đã hiện danh sách — giữ tương thích nếu mở từ khóa EXAM
        filter = CourseFilter.EXAM
        selectChip(binding.chipExam, listOf(binding.chipVocab, binding.chipGrammar, binding.chipExam, binding.chipListen))
        refresh(animate = true)
    }

    private fun observeCourses() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            userCefr = courseCatalog.loadUserCefr(uid)
        }
        courseListener = courseCatalog.observePublishedCourses(
            onUpdate = { list ->
                publishedCourses = list
                rebuildCourses()
            },
            onError = {
                Toast.makeText(this, it.message ?: "Không tải được khóa học", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun rebuildCourses() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            userCefr = courseCatalog.loadUserCefr(uid)
            val skillFilter = when (filter) {
                CourseFilter.EXAM, CourseFilter.LISTEN -> null
                else -> filter
            }
            dashCourses = if (filter == CourseFilter.EXAM || filter == CourseFilter.LISTEN) {
                emptyList()
            } else {
                courseCatalog.buildDashCourses(uid, publishedCourses, userCefr, skillFilter, query)
            }
            refresh(animate = false)
        }
    }

    private fun observePracticeExams() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        practiceListener = practiceRepository.observePracticeExams(
            uid = uid,
            onUpdate = { exams ->
                practiceLoaded = true
                practiceExams = exams
                if (filter == CourseFilter.EXAM) refresh(animate = false)
            },
            onError = { error ->
                Toast.makeText(
                    this,
                    error.message ?: "Không tải được đề",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    override fun onResume() {
        super.onResume()
        if (publishedCourses.isNotEmpty()) rebuildCourses()
        else refresh(animate = false)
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
                if (filter == CourseFilter.LISTEN) refresh(animate = false)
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
        val showCourses = filter == CourseFilter.VOCAB || filter == CourseFilter.GRAMMAR
        val showExams = filter == CourseFilter.EXAM
        val showListen = filter == CourseFilter.LISTEN

        val courses = if (showCourses) dashCourses else emptyList()
        val exams = if (showExams) filteredExams() else emptyList()
        val lessons = if (showListen) filteredListen() else emptyList()

        binding.etSearch.hint = when (filter) {
            CourseFilter.EXAM -> getString(R.string.practice_search_hint_exam)
            CourseFilter.LISTEN -> getString(R.string.listen_title)
            else -> getString(R.string.dash_search_courses)
        }

        courseAdapter.submitList(courses.toList())
        examHeaderAdapter.setTitle("")
        examAdapter.submitList(exams.toList())
        listenHeaderAdapter.setTitle("")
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
        courseListener?.remove()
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
