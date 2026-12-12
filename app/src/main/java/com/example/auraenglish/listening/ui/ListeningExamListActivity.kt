package com.example.auraenglish.listening.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.databinding.ActivityListeningExamListBinding
import com.example.auraenglish.listening.adapter.ListeningExamAdapter
import com.example.auraenglish.listening.data.ListeningFirestoreRepository
import com.example.auraenglish.listening.data.ListeningSession
import com.example.auraenglish.practice.helper.PracticeNavHelper
import com.example.auraenglish.practice.helper.PracticeTab
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

// Danh sách đề luyện nghe — đọc realtime từ Firestore `listening_exams`
class ListeningExamListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListeningExamListBinding
    private lateinit var adapter: ListeningExamAdapter
    private val repository = ListeningFirestoreRepository()
    private var listener: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityListeningExamListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        adapter = ListeningExamAdapter { exam ->
            lifecycleScope.launch {
                val result = repository.loadExam(exam.id)
                result.onSuccess {
                    startActivity(
                        Intent(this@ListeningExamListActivity, ListeningQuestionActivity::class.java)
                            .putExtra(ListeningSession.EXTRA_EXAM_ID, exam.id)
                    )
                }.onFailure { err ->
                    Toast.makeText(
                        this@ListeningExamListActivity,
                        err.message ?: "Không mở được bài nghe",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        binding.examList.layoutManager = LinearLayoutManager(this)
        binding.examList.adapter = adapter
        binding.examList.setHasFixedSize(true)

        PracticeNavHelper.bind(this, binding.bottomNavInclude, PracticeTab.PRACTICE)
        observeExams()
    }

    private fun observeExams() {
        listener = repository.observeListeningExams(
            onUpdate = { exams ->
                exams.forEach { ListeningSession.refreshProgress(it) }
                adapter.submitList(exams.toList())
                if (exams.isEmpty()) {
                    Toast.makeText(this, "Chưa có bài nghe trong kho đề", Toast.LENGTH_SHORT).show()
                }
            },
            onError = { err ->
                Toast.makeText(this, err.message ?: "Lỗi tải danh sách bài nghe", Toast.LENGTH_SHORT).show()
                adapter.submitList(emptyList())
            }
        )
    }

    override fun onDestroy() {
        listener?.remove()
        super.onDestroy()
    }
}
