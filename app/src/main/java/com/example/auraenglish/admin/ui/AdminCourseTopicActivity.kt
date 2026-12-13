package com.example.auraenglish.admin.ui

import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.R
import com.example.auraenglish.admin.data.AdminCourseContentRepository
import com.example.auraenglish.admin.data.AdminListeningQuestion
import com.example.auraenglish.admin.data.CourseLesson
import com.example.auraenglish.admin.data.CourseTopic
import com.example.auraenglish.core.media.CloudinaryUploader
import com.example.auraenglish.databinding.ActivityAdminCourseTopicsBinding
import com.example.auraenglish.databinding.DialogAdminListeningFormBinding
import com.example.auraenglish.databinding.DialogAdminListeningQuestionBinding
import com.example.auraenglish.databinding.ItemAdminListeningQuestionBinding
import com.example.auraenglish.databinding.ItemAdminSubExamBinding
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

class AdminCourseTopicActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminCourseTopicsBinding
    private val repository = AdminCourseContentRepository()

    private var courseId: String = ""
    private var selectedTopic: CourseTopic? = null
    private var selectedLesson: CourseLesson? = null
    private var lessons: List<CourseLesson> = emptyList()

    private var topicListener: ListenerRegistration? = null
    private var lessonListener: ListenerRegistration? = null

    private val topicAdapter = TopicAdapter()
    private val lessonAdapter = LessonAdapter()
    private val questionAdapter = QuestionAdapter()
    private var activeQuestionForm: DialogAdminListeningQuestionBinding? = null

    private val pickAudioLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val form = activeQuestionForm ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            form.btnPickAudio.isEnabled = false
            form.btnConfirm.isEnabled = false
            form.btnPickAudio.text = "Đang tải audio lên Cloudinary..."
            try {
                val folder = CloudinaryUploader.examFolder(
                    selectedLesson?.title?.ifBlank { selectedTopic?.title } ?: selectedTopic?.title
                )
                val url = CloudinaryUploader.uploadAudio(applicationContext, uri, folder)
                form.etAudio.setText(url)
                toast("Đã tải audio lên Cloudinary")
            } catch (e: Exception) {
                toast(e.localizedMessage ?: "Upload audio thất bại")
            } finally {
                form.btnPickAudio.isEnabled = true
                form.btnConfirm.isEnabled = true
                form.btnPickAudio.text = "Chọn file Audio tải lên Cloudinary"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAdminCourseTopicsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        courseId = intent.getStringExtra(EXTRA_COURSE_ID).orEmpty()
        if (courseId.isEmpty()) {
            finish()
            return
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        binding.tvCourseTitle.text = intent.getStringExtra(EXTRA_COURSE_TITLE).orEmpty()
        binding.btnBack.setOnClickListener {
            if (selectedLesson != null) {
                showLessons()
            } else {
                finish()
            }
        }
        binding.btnAddTopic.setOnClickListener { promptName("Thêm chủ đề") { createTopic(it) } }
        binding.btnAddLesson.setOnClickListener {
            val topic = selectedTopic ?: return@setOnClickListener
            val currentLesson = selectedLesson
            if (currentLesson != null) {
                showQuestionDialog(currentLesson, null, null)
            } else {
                promptName("Thêm bài học") { createLesson(topic, it) }
            }
        }
        binding.btnImport.setOnClickListener { showImportDialog() }
        binding.btnDeleteCourse.setOnClickListener { confirmDeleteCourse() }

        binding.rvTopics.layoutManager = LinearLayoutManager(this)
        binding.rvTopics.adapter = topicAdapter
        binding.rvLessons.layoutManager = LinearLayoutManager(this)
        binding.rvLessons.adapter = lessonAdapter

        observeTopics()
    }

    private fun observeTopics() {
        topicListener?.remove()
        topicListener = repository.observeTopics(
            courseId,
            onUpdate = { list ->
                binding.tvTopicHeader.text = "Danh sách chủ đề (${list.size})"
                topicAdapter.submit(list, selectedTopic?.id)
                val current = selectedTopic
                val still = current != null && list.any { it.id == current.id }
                if (!still) {
                    list.firstOrNull()?.let { selectTopic(it) } ?: clearTopic()
                } else {
                    selectedTopic = list.first { it.id == current!!.id }
                }
            },
            onError = { toast(it.message ?: "Không tải được chủ đề") }
        )
    }

    private fun selectTopic(topic: CourseTopic) {
        selectedTopic = topic
        selectedLesson = null
        topicAdapter.updateSelected(topic.id)
        lessonListener?.remove()
        lessonListener = repository.observeLessons(
            courseId,
            topic.id,
            onUpdate = { list ->
                lessons = list
                if (selectedLesson != null) {
                    val fresh = list.find { it.id == selectedLesson?.id }
                    if (fresh == null) showLessons() else showQuestions(fresh)
                } else {
                    showLessons()
                }
            },
            onError = { toast(it.message ?: "Không tải được bài học") }
        )
    }

    private fun clearTopic() {
        selectedTopic = null
        selectedLesson = null
        lessonListener?.remove()
        lessons = emptyList()
        binding.rvLessons.adapter = lessonAdapter
        lessonAdapter.submit(emptyList())
        binding.tvLessonHeader.text = "Chọn một chủ đề để thêm bài học"
        binding.btnAddLesson.isVisible = false
        binding.btnImport.isVisible = false
        binding.tvEmpty.isVisible = true
        binding.tvEmpty.text = "Bấm + Chủ đề để thêm chủ đề vào khóa."
    }

    private fun showLessons() {
        val topic = selectedTopic ?: return
        selectedLesson = null
        binding.rvLessons.adapter = lessonAdapter
        lessonAdapter.submit(lessons)
        binding.tvLessonHeader.text = "${topic.title} • ${lessons.size} bài học"
        binding.btnAddLesson.isVisible = true
        binding.btnAddLesson.text = "+ Bài học"
        binding.btnImport.isVisible = true
        binding.tvEmpty.isVisible = lessons.isEmpty()
        binding.tvEmpty.text = "Chủ đề này chưa có bài. Thêm bài học hoặc import câu."
    }

    private fun showQuestions(lesson: CourseLesson) {
        selectedLesson = lesson
        binding.rvLessons.adapter = questionAdapter
        questionAdapter.submit(lesson.questions)
        binding.tvLessonHeader.text = "← ${lesson.title} • ${lesson.questionCount} câu"
        binding.btnAddLesson.isVisible = true
        binding.btnAddLesson.text = "+ Câu"
        binding.btnImport.isVisible = true
        binding.tvEmpty.isVisible = lesson.questions.isEmpty()
        binding.tvEmpty.text = "Bài này chưa có câu."
        binding.tvLessonHeader.setOnClickListener { showLessons() }
    }

    private fun confirmDeleteCourse() {
        AlertDialog.Builder(this)
            .setTitle("Xóa khóa nghe?")
            .setMessage("Xóa khóa cùng toàn bộ chủ đề và bài học. Học viên sẽ không còn thấy các bài này.")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa") { _, _ ->
                lifecycleScope.launch {
                    val result = repository.deleteCourse(courseId)
                    if (result.isSuccess) finish() else toast(result.exceptionOrNull()?.message ?: "Không xóa được khóa")
                }
            }
            .show()
    }

    private fun createTopic(title: String) {
        lifecycleScope.launch {
            val result = repository.createTopic(courseId, title)
            toast(if (result.isSuccess) "Đã thêm chủ đề \"$title\"" else result.exceptionOrNull()?.message ?: "Không thêm được chủ đề")
        }
    }

    private fun createLesson(topic: CourseTopic, title: String) {
        lifecycleScope.launch {
            val result = repository.createLesson(courseId, topic.id, title)
            toast(if (result.isSuccess) "Đã thêm bài \"$title\"" else result.exceptionOrNull()?.message ?: "Không thêm được bài")
        }
    }

    private fun showQuestionDialog(
        lesson: CourseLesson,
        editIndex: Int?,
        existing: AdminListeningQuestion?
    ) {
        val topic = selectedTopic ?: return
        val form = DialogAdminListeningQuestionBinding.inflate(LayoutInflater.from(this))
        val dialog = dialog(form.root)
        activeQuestionForm = form
        dialog.setOnDismissListener {
            if (activeQuestionForm === form) activeQuestionForm = null
        }

        form.tvDialogTitle.text = if (existing == null) "Thêm câu nghe" else "Sửa câu ${existing.number}"
        form.etAudio.setText(existing?.audioUrl.orEmpty())
        form.etAnswer.setText(existing?.answerText.orEmpty())
        form.btnPickAudio.setOnClickListener {
            pickAudioLauncher.launch("audio/*")
        }
        form.btnCancel.setOnClickListener { dialog.dismiss() }
        form.btnConfirm.setOnClickListener {
            val answer = form.etAnswer.text?.toString()?.trim().orEmpty()
            val audio = form.etAudio.text?.toString()?.trim().orEmpty()
            if (answer.isEmpty()) {
                toast("Nhập câu đúng")
                return@setOnClickListener
            }
            val updatedList = lesson.questions.toMutableList()
            if (editIndex == null) {
                updatedList.add(
                    AdminListeningQuestion(
                        number = updatedList.size + 1,
                        audioUrl = audio,
                        answerText = answer
                    )
                )
            } else if (editIndex in updatedList.indices) {
                updatedList[editIndex] = updatedList[editIndex].copy(
                    audioUrl = audio,
                    answerText = answer
                )
            }
            dialog.dismiss()
            lifecycleScope.launch {
                val result = repository.replaceLessonQuestions(courseId, topic.id, lesson.id, lesson.title, updatedList)
                toast(if (result.isSuccess) "Đã lưu câu nghe" else result.exceptionOrNull()?.message ?: "Không lưu được câu")
            }
        }
        dialog.show()
    }

    private fun showImportDialog() {
        val topic = selectedTopic ?: return
        val form = DialogAdminListeningFormBinding.inflate(LayoutInflater.from(this))
        val dialog = dialog(form.root)
        val lesson = selectedLesson
        form.tvDialogTitle.text = if (lesson == null) "Import câu vào chủ đề" else "Import câu vào bài"
        form.etTitle.setText(lesson?.title.orEmpty())
        form.titleBlock.isVisible = lesson == null
        form.tvJsonHint.text = "Mỗi câu cần answerText và audioUrl. Sẽ tạo một bài học mới trong chủ đề này."
        if (lesson != null) {
            form.tvJsonHint.text = "JSON thay toàn bộ câu của bài \"${lesson.title}\"."
        }
        form.etJson.hint = "{ \"questions\": [ { \"audioUrl\": \"https://res.cloudinary.com/.../cau_01.mp3\", \"answerText\": \"The meeting starts at nine.\" } ] }"
        form.btnConfirm.text = "Import"
        form.btnCancel.setOnClickListener { dialog.dismiss() }
        form.btnConfirm.setOnClickListener {
            val raw = form.etJson.text?.toString().orEmpty()
            val parsed = repository.parseQuestions(raw)
            if (parsed.isFailure) {
                toast(parsed.exceptionOrNull()?.message ?: "JSON không hợp lệ")
                return@setOnClickListener
            }
            val title = form.etTitle.text?.toString()?.trim().orEmpty().ifBlank { "Bài nghe" }
            dialog.dismiss()
            lifecycleScope.launch {
                val result = if (lesson == null) {
                    repository.importLesson(courseId, topic.id, title, raw)
                } else {
                    repository.replaceLessonQuestions(courseId, topic.id, lesson.id, lesson.title, parsed.getOrThrow()).map { parsed.getOrThrow().size }
                }
                toast(
                    result.fold(
                        onSuccess = { "Đã import $it câu" },
                        onFailure = { it.message ?: "Không import được" }
                    )
                )
            }
        }
        dialog.show()
    }

    private fun promptName(title: String, onSave: (String) -> Unit) {
        val input = EditText(this).apply {
            hint = "Nhập tên"
            setPadding(48, 24, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu") { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isEmpty()) toast("Không được để trống") else onSave(name)
            }
            .show()
    }

    private fun confirmDeleteTopic(topic: CourseTopic) {
        AlertDialog.Builder(this)
            .setTitle("Xóa chủ đề?")
            .setMessage("Xóa \"${topic.title}\" cùng các bài học bên trong?")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa") { _, _ ->
                lifecycleScope.launch {
                    val result = repository.deleteTopic(courseId, topic.id)
                    toast(if (result.isSuccess) "Đã xóa chủ đề" else result.exceptionOrNull()?.message ?: "Không xóa được")
                }
            }
            .show()
    }

    private fun confirmDeleteLesson(lesson: CourseLesson) {
        val topic = selectedTopic ?: return
        AlertDialog.Builder(this)
            .setTitle("Xóa bài học?")
            .setMessage(lesson.title)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa") { _, _ ->
                lifecycleScope.launch {
                    val result = repository.deleteLesson(courseId, topic.id, lesson.id)
                    toast(if (result.isSuccess) "Đã xóa bài" else result.exceptionOrNull()?.message ?: "Không xóa được")
                }
            }
            .show()
    }

    private fun confirmDeleteQuestion(index: Int) {
        val topic = selectedTopic ?: return
        val lesson = selectedLesson ?: return
        val next = lesson.questions.filterIndexed { i, _ -> i != index }
        lifecycleScope.launch {
            val result = repository.replaceLessonQuestions(courseId, topic.id, lesson.id, lesson.title, next)
            toast(if (result.isSuccess) "Đã xóa câu" else result.exceptionOrNull()?.message ?: "Không xóa được")
        }
    }

    private fun dialog(content: android.view.View): Dialog {
        return Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(content)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        topicListener?.remove()
        lessonListener?.remove()
        super.onDestroy()
    }

    private inner class TopicAdapter : RecyclerView.Adapter<TopicAdapter.VH>() {
        private var items: List<CourseTopic> = emptyList()
        private var selectedId: String? = null

        fun submit(newItems: List<CourseTopic>, currentId: String?) {
            items = newItems
            selectedId = currentId
            notifyDataSetChanged()
        }

        fun updateSelected(id: String) {
            selectedId = id
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val binding = ItemAdminSubExamBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(binding)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        inner class VH(private val b: ItemAdminSubExamBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: CourseTopic) {
                val selected = item.id == selectedId
                b.tvSubExamTitle.text = item.title
                b.tvSubExamMeta.text = "${item.lessonCount} bài học"
                b.btnDeleteSubExam.text = "Xóa"
                b.cardSubExam.strokeColor = ContextCompat.getColor(
                    b.root.context,
                    if (selected) R.color.admin_primary else R.color.admin_border
                )
                b.cardSubExam.strokeWidth = if (selected) 3 else 1
                b.root.setOnClickListener { selectTopic(item) }
                b.btnDeleteSubExam.setOnClickListener { confirmDeleteTopic(item) }
            }
        }
    }

    private inner class LessonAdapter : RecyclerView.Adapter<LessonAdapter.VH>() {
        private var items: List<CourseLesson> = emptyList()

        fun submit(newItems: List<CourseLesson>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val binding = ItemAdminSubExamBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(binding)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        inner class VH(private val b: ItemAdminSubExamBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: CourseLesson) {
                b.tvSubExamTitle.text = item.title
                b.tvSubExamMeta.text = "${item.questionCount} câu"
                b.btnDeleteSubExam.text = "Xóa"
                b.root.setOnClickListener { showQuestions(item) }
                b.btnDeleteSubExam.setOnClickListener { confirmDeleteLesson(item) }
            }
        }
    }

    private inner class QuestionAdapter : RecyclerView.Adapter<QuestionAdapter.VH>() {
        private var items: List<AdminListeningQuestion> = emptyList()

        fun submit(newItems: List<AdminListeningQuestion>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val binding = ItemAdminListeningQuestionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(binding)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(position, items[position])

        inner class VH(private val b: ItemAdminListeningQuestionBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(index: Int, item: AdminListeningQuestion) {
                b.tvNumber.text = "Câu ${item.number}"
                b.tvAnswer.text = item.answerText
                b.tvAudio.text = item.audioUrl.ifBlank { "Chưa có audio" }
                b.btnEdit.isVisible = true
                b.btnEdit.setOnClickListener {
                    selectedLesson?.let { lesson -> showQuestionDialog(lesson, index, item) }
                }
                b.btnDelete.setOnClickListener { confirmDeleteQuestion(index) }
            }
        }
    }

    companion object {
        const val EXTRA_COURSE_ID = "extra_course_id"
        const val EXTRA_COURSE_TITLE = "extra_course_title"
    }
}
