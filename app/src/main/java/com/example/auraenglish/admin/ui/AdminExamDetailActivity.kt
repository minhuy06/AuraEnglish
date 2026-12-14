package com.example.auraenglish.admin.ui

import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.R
import com.example.auraenglish.admin.data.AdminExamShopRepository
import com.example.auraenglish.admin.data.ExamQuestionItem
import com.example.auraenglish.admin.data.ExamSkillType
import com.example.auraenglish.admin.data.SubExamItem
import com.example.auraenglish.core.media.CloudinaryUploader
import com.example.auraenglish.databinding.ActivityAdminExamDetailBinding
import com.example.auraenglish.databinding.DialogImportQuestionsJsonBinding
import com.example.auraenglish.databinding.ItemAdminQuestionBinding
import com.example.auraenglish.databinding.ItemAdminSubExamBinding
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

// Quản lý danh sách Đề thi con & Câu hỏi trong 1 Bộ đề (`toeic_exams/{setId}/exams/{subExamId}/questions`)
class AdminExamDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminExamDetailBinding
    private val repository = AdminExamShopRepository()

    private var setId: String = ""
    private var setTitle: String = ""
    private var selectedSubExam: SubExamItem? = null

    private var subExamListener: ListenerRegistration? = null
    private var questionListener: ListenerRegistration? = null

    private val subExamAdapter = SubExamAdapter()
    private val questionAdapter = QuestionAdapter()

    private var activeImageInput: EditText? = null
    private var activeAudioInput: EditText? = null
    private var activeImageButton: Button? = null
    private var activeAudioButton: Button? = null

    private val pickQuestionImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val input = activeImageInput ?: return@registerForActivityResult
        val btn = activeImageButton
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            btn?.isEnabled = false
            btn?.text = "Đang tải ảnh lên Cloudinary..."
            try {
                val folder = CloudinaryUploader.examFolder(
                    selectedSubExam?.title?.ifBlank { setTitle } ?: setTitle
                )
                val url = CloudinaryUploader.uploadImage(applicationContext, uri, folder)
                input.setText(url)
                Toast.makeText(this@AdminExamDetailActivity, "Đã tải ảnh lên Cloudinary", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@AdminExamDetailActivity,
                    e.localizedMessage ?: "Upload ảnh thất bại",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                btn?.isEnabled = true
                btn?.text = "Chọn ảnh tải lên Cloudinary"
            }
        }
    }

    private val pickQuestionAudioLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val input = activeAudioInput ?: return@registerForActivityResult
        val btn = activeAudioButton
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            btn?.isEnabled = false
            btn?.text = "Đang tải audio lên Cloudinary..."
            try {
                val folder = CloudinaryUploader.examFolder(
                    selectedSubExam?.title?.ifBlank { setTitle } ?: setTitle
                )
                val url = CloudinaryUploader.uploadAudio(applicationContext, uri, folder)
                input.setText(url)
                Toast.makeText(this@AdminExamDetailActivity, "Đã tải audio lên Cloudinary", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@AdminExamDetailActivity,
                    e.localizedMessage ?: "Upload audio thất bại",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                btn?.isEnabled = true
                btn?.text = "Chọn audio tải lên Cloudinary"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAdminExamDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setId = intent.getStringExtra(EXTRA_SET_ID).orEmpty()
        setTitle = intent.getStringExtra(EXTRA_SET_TITLE).orEmpty()
        if (setId.isEmpty()) {
            finish()
            return
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        binding.tvSetTitle.text = setTitle
        binding.btnBack.setOnClickListener { finish() }
        binding.btnAddSubExam.setOnClickListener { showCreateSubExamDialog() }
        binding.btnImportJson.setOnClickListener {
            selectedSubExam?.let { showImportWithPreviewDialog(it) }
        }

        binding.rvSubExams.apply {
            layoutManager = LinearLayoutManager(this@AdminExamDetailActivity)
            adapter = subExamAdapter
        }
        binding.rvQuestions.apply {
            layoutManager = LinearLayoutManager(this@AdminExamDetailActivity)
            adapter = questionAdapter
        }

        observeSubExams()
    }

    private fun observeSubExams() {
        subExamListener?.remove()
        subExamListener = repository.observeSubExams(
            setId = setId,
            onUpdate = { list ->
                binding.tvSubExamHeader.text = "Danh sách đề trong bộ (${list.size})"
                subExamAdapter.submit(list, selectedSubExam?.id)

                val current = selectedSubExam
                val stillExists = current != null && list.any { it.id == current.id }
                if (!stillExists) {
                    val first = list.firstOrNull()
                    if (first != null) {
                        selectSubExam(first)
                    } else {
                        selectedSubExam = null
                        questionListener?.remove()
                        questionAdapter.submit(emptyList())
                        binding.tvQuestionsHeader.text = "Chưa có đề nào trong bộ"
                        binding.btnImportJson.isVisible = false
                        binding.tvEmptyQuestions.isVisible = true
                    }
                } else {
                    val refreshed = list.first { it.id == current!!.id }
                    selectedSubExam = refreshed
                    binding.tvQuestionsHeader.text = "${refreshed.title} (${refreshed.questionCount} câu)"
                }
            },
            onError = { err ->
                Toast.makeText(this, err.message ?: "Lỗi tải danh sách đề", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun selectSubExam(exam: SubExamItem) {
        selectedSubExam = exam
        subExamAdapter.updateSelected(exam.id)
        binding.tvQuestionsHeader.text = "${exam.title} (${exam.questionCount} câu)"
        binding.btnImportJson.isVisible = true

        questionListener?.remove()
        questionListener = repository.observeQuestions(
            setId = setId,
            subExamId = exam.id,
            onUpdate = { questions ->
                questionAdapter.submit(questions)
                binding.tvQuestionsHeader.text = "${exam.title} (${questions.size} câu)"
                binding.tvEmptyQuestions.isVisible = questions.isEmpty()
            },
            onError = { err ->
                Toast.makeText(this, err.message ?: "Lỗi tải câu hỏi", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun showCreateSubExamDialog() {
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * density).toInt(), pad, (4 * density).toInt())
        }
        val etTitle = EditText(this).apply {
            hint = "VD: Đề thi TOEIC số 01"
        }
        var selectedSkill = ExamSkillType.FULL
        val etDuration = EditText(this).apply {
            hint = "Thời gian làm bài (phút)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(selectedSkill.defaultDurationMinutes().toString())
            setPadding(paddingLeft, (8 * density).toInt(), paddingRight, paddingBottom)
        }
        val skillLabel = TextView(this).apply {
            text = getString(R.string.admin_sub_exam_skill_label)
            setTextColor(ContextCompat.getColor(this@AdminExamDetailActivity, R.color.admin_text_muted))
            textSize = 12f
            setPadding(0, (12 * density).toInt(), 0, (6 * density).toInt())
        }
        val skillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val skillOptions = listOf(
            ExamSkillType.FULL to getString(R.string.admin_skill_full),
            ExamSkillType.LISTENING to getString(R.string.admin_skill_listening_only),
            ExamSkillType.READING to getString(R.string.admin_skill_reading_only)
        )
        val skillChips = mutableListOf<TextView>()
        fun paintSkillChips() {
            skillChips.forEachIndexed { index, chip ->
                val active = skillOptions[index].first == selectedSkill
                chip.setBackgroundResource(R.drawable.bg_admin_type_option)
                chip.isSelected = active
                chip.setTextColor(
                    ContextCompat.getColor(
                        this,
                        if (active) R.color.admin_primary else R.color.admin_text_muted
                    )
                )
                chip.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
        }
        skillOptions.forEachIndexed { index, (skill, label) ->
            val chip = TextView(this).apply {
                text = label
                gravity = android.view.Gravity.CENTER
                textSize = 12f
                setPadding((8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = (6 * density).toInt()
                }
                setOnClickListener {
                    selectedSkill = skill
                    etDuration.setText(skill.defaultDurationMinutes().toString())
                    paintSkillChips()
                }
            }
            skillChips += chip
            skillRow.addView(chip)
        }
        paintSkillChips()
        container.addView(etTitle)
        container.addView(skillLabel)
        container.addView(skillRow)
        container.addView(etDuration)

        AlertDialog.Builder(this)
            .setTitle("Thêm đề mới vào bộ")
            .setView(container)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Tạo đề") { _, _ ->
                val title = etTitle.text?.toString()?.trim().orEmpty()
                if (title.isEmpty()) {
                    Toast.makeText(this, "Vui lòng nhập tên đề", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val duration = etDuration.text?.toString()?.trim()?.toIntOrNull()
                    ?: selectedSkill.defaultDurationMinutes()
                lifecycleScope.launch {
                    val res = repository.createSubExam(setId, title, duration, selectedSkill)
                    Toast.makeText(
                        this@AdminExamDetailActivity,
                        if (res.isSuccess) "Đã tạo \"$title\" (${selectedSkill.label})"
                        else (res.exceptionOrNull()?.message ?: "Lỗi tạo đề"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    private fun confirmDeleteSubExam(exam: SubExamItem) {
        AlertDialog.Builder(this)
            .setTitle("Xóa đề thi?")
            .setMessage("Xóa \"${exam.title}\" cùng toàn bộ ${exam.questionCount} câu hỏi bên trong?")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa đề") { _, _ ->
                lifecycleScope.launch {
                    val res = repository.deleteSubExam(setId, exam.id)
                    Toast.makeText(
                        this@AdminExamDetailActivity,
                        if (res.isSuccess) "Đã xóa \"${exam.title}\"" else (res.exceptionOrNull()?.message ?: "Xóa thất bại"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    private fun confirmDeleteQuestion(q: ExamQuestionItem) {
        val exam = selectedSubExam ?: return
        AlertDialog.Builder(this)
            .setTitle("Xóa câu hỏi?")
            .setMessage("Xóa câu #${q.order} (Part ${q.part}) khỏi \"${exam.title}\"?")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa") { _, _ ->
                lifecycleScope.launch {
                    val res = repository.deleteQuestion(setId, exam.id, q.id)
                    Toast.makeText(
                        this@AdminExamDetailActivity,
                        if (res.isSuccess) "Đã xóa câu hỏi" else (res.exceptionOrNull()?.message ?: "Xóa thất bại"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    private fun showImportWithPreviewDialog(exam: SubExamItem) {
        val dlgBinding = DialogImportQuestionsJsonBinding.inflate(LayoutInflater.from(this))
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(dlgBinding.root)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        var parsedPreview: List<ExamQuestionItem>? = null
        dlgBinding.tvExamTitle.text = "${exam.title} (hiện có ${exam.questionCount} câu)"

        dlgBinding.etJsonInput.doAfterTextChanged {
            parsedPreview = null
        }

        dlgBinding.btnPreview.setOnClickListener {
            val raw = dlgBinding.etJsonInput.text?.toString()?.trim().orEmpty()
            if (raw.isEmpty()) {
                Toast.makeText(this, "Vui lòng dán JSON trước khi xem trước", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val result = repository.parseQuestionsFromJson(raw)
            result.fold(
                onSuccess = { list ->
                    parsedPreview = list
                    val partSummary = list.groupBy { it.part }
                        .toSortedMap()
                        .entries
                        .joinToString(", ") { (p, qs) -> "Part $p: ${qs.size}" }
                    dlgBinding.tvPreviewSummary.text = "Hợp lệ: ${list.size} câu ($partSummary)"
                    dlgBinding.tvPreviewSummary.setTextColor(ContextCompat.getColor(this, R.color.admin_success))
                    dlgBinding.tvPreviewSummary.isVisible = true

                    val previewText = list.mapIndexed { idx, q ->
                        val title = q.content.ifEmpty { "[Câu nghe Part ${q.part}]" }
                        "${idx + 1}. [P${q.part}] $title → Đáp án: ${q.correctLetter}"
                    }.joinToString("\n")
                    dlgBinding.tvPreviewList.text = previewText
                    dlgBinding.tvPreviewList.isVisible = true
                },
                onFailure = { err ->
                    parsedPreview = null
                    dlgBinding.tvPreviewSummary.text = "Lỗi JSON: ${err.message}"
                    dlgBinding.tvPreviewSummary.setTextColor(Color.parseColor("#D93025"))
                    dlgBinding.tvPreviewSummary.isVisible = true
                    dlgBinding.tvPreviewList.isVisible = false
                }
            )
        }

        dlgBinding.btnCancel.setOnClickListener { dialog.dismiss() }
        dlgBinding.btnConfirm.setOnClickListener {
            val items = parsedPreview ?: run {
                val raw = dlgBinding.etJsonInput.text?.toString()?.trim().orEmpty()
                if (raw.isEmpty()) {
                    Toast.makeText(this, "Vui lòng dán JSON trước khi import", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val parsed = repository.parseQuestionsFromJson(raw)
                parsed.getOrElse { err ->
                    dlgBinding.tvPreviewSummary.text = "Lỗi JSON: ${err.message}"
                    dlgBinding.tvPreviewSummary.setTextColor(Color.parseColor("#D93025"))
                    dlgBinding.tvPreviewSummary.isVisible = true
                    return@setOnClickListener
                }
            }
            dialog.dismiss()
            lifecycleScope.launch {
                val res = repository.saveQuestionsToSubExam(setId, exam.id, items)
                Toast.makeText(
                    this@AdminExamDetailActivity,
                    res.fold(
                        onSuccess = { "Đã import $it câu hỏi vào \"${exam.title}\"" },
                        onFailure = { "Lỗi lưu Firestore: ${it.message}" }
                    ),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        dialog.show()
    }

    override fun onDestroy() {
        super.onDestroy()
        subExamListener?.remove()
        questionListener?.remove()
    }

    private inner class SubExamAdapter : RecyclerView.Adapter<SubExamAdapter.VH>() {
        private var items: List<SubExamItem> = emptyList()
        private var selectedId: String? = null

        fun submit(newItems: List<SubExamItem>, currentSelectedId: String?) {
            items = newItems
            selectedId = currentSelectedId
            notifyDataSetChanged()
        }

        fun updateSelected(id: String) {
            selectedId = id
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemAdminSubExamBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        inner class VH(private val b: ItemAdminSubExamBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: SubExamItem) {
                val selected = item.id == selectedId
                b.tvSubExamTitle.text = item.title
                b.tvSubExamMeta.text =
                    "${item.skillType.label} • ${item.questionCount} câu hỏi • ${item.durationMinutes} phút"
                b.cardSubExam.strokeColor = ContextCompat.getColor(
                    b.root.context,
                    if (selected) R.color.admin_primary else R.color.admin_border
                )
                b.cardSubExam.strokeWidth = if (selected) 3 else 1
                b.root.setOnClickListener { selectSubExam(item) }
                b.btnDeleteSubExam.setOnClickListener { confirmDeleteSubExam(item) }
            }
        }
    }

    private inner class QuestionAdapter : RecyclerView.Adapter<QuestionAdapter.VH>() {
        private var items: List<ExamQuestionItem> = emptyList()

        fun submit(newItems: List<ExamQuestionItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemAdminQuestionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        inner class VH(private val b: ItemAdminQuestionBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(q: ExamQuestionItem) {
                b.tvPartBadge.text = "Part ${q.part} • Câu ${q.order}"
                val tags = buildList {
                    if (q.audioUrl.isNotEmpty()) add("Audio")
                    if (q.imageUrl.isNotEmpty()) add("Ảnh")
                    if (q.passage.isNotEmpty()) add("Đoạn văn")
                }
                b.tvMediaTags.text = tags.joinToString(" • ")

                b.tvPassage.isVisible = q.passage.isNotEmpty()
                b.tvPassage.text = q.passage

                b.tvQuestionContent.text = q.content.ifEmpty { "[Câu nghe Part ${q.part}]" }
                val letters = listOf("A", "B", "C", "D")
                b.tvOptions.text = q.options.mapIndexed { i, opt ->
                    "${letters.getOrElse(i) { "?" }}. $opt"
                }.joinToString("\n")
                b.tvCorrectAnswer.text = "Đáp án đúng: ${q.correctLetter}"
                b.btnEditMedia.setOnClickListener { showEditQuestionMediaDialog(q) }
                b.btnDeleteQuestion.setOnClickListener { confirmDeleteQuestion(q) }
            }
        }
    }

    private fun showEditQuestionMediaDialog(q: ExamQuestionItem) {
        val exam = selectedSubExam ?: return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val tvImgLabel = TextView(this).apply { text = "Link ảnh (Cloudinary)" }
        val etImg = EditText(this).apply {
            hint = "https://res.cloudinary.com/.../image.png"
            setText(q.imageUrl)
        }
        val btnImg = Button(this).apply {
            text = "Chọn ảnh tải lên Cloudinary"
            setOnClickListener {
                pickQuestionImageLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        }
        val tvAudioLabel = TextView(this).apply {
            text = "Link audio (Cloudinary)"
            setPadding(0, 20, 0, 0)
        }
        val etAudio = EditText(this).apply {
            hint = "https://res.cloudinary.com/.../audio.mp3"
            setText(q.audioUrl)
        }
        val btnAudio = Button(this).apply {
            text = "Chọn audio tải lên Cloudinary"
            setOnClickListener { pickQuestionAudioLauncher.launch("audio/*") }
        }
        container.addView(tvImgLabel)
        container.addView(etImg)
        container.addView(btnImg)
        container.addView(tvAudioLabel)
        container.addView(etAudio)
        container.addView(btnAudio)

        activeImageInput = etImg
        activeAudioInput = etAudio
        activeImageButton = btnImg
        activeAudioButton = btnAudio

        val dlg = AlertDialog.Builder(this)
            .setTitle("Ảnh & Audio — Câu #${q.order} (Part ${q.part})")
            .setView(container)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu") { _, _ ->
                val newImg = etImg.text?.toString().orEmpty()
                val newAudio = etAudio.text?.toString().orEmpty()
                lifecycleScope.launch {
                    val res = repository.updateQuestionMedia(setId, exam.id, q.id, newImg, newAudio)
                    Toast.makeText(
                        this@AdminExamDetailActivity,
                        if (res.isSuccess) "Đã cập nhật ảnh/audio" else (res.exceptionOrNull()?.message ?: "Lưu thất bại"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .create()
        dlg.setOnDismissListener {
            if (activeImageInput === etImg) activeImageInput = null
            if (activeAudioInput === etAudio) activeAudioInput = null
            if (activeImageButton === btnImg) activeImageButton = null
            if (activeAudioButton === btnAudio) activeAudioButton = null
        }
        dlg.show()
    }

    companion object {
        const val EXTRA_SET_ID = "extra_set_id"
        const val EXTRA_SET_TITLE = "extra_set_title"
    }
}
