package com.example.auraenglish.listening.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.recommendation.CefrRecommendationHelper
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.core.ui.UserFacingError
import com.example.auraenglish.databinding.ActivityListeningExamListBinding
import com.example.auraenglish.listening.adapter.ListeningExamAdapter
import com.example.auraenglish.listening.data.ListeningExam
import com.example.auraenglish.listening.data.ListeningFirestoreRepository
import com.example.auraenglish.listening.data.ListeningSession
import com.example.auraenglish.practice.helper.PracticeNavHelper
import com.example.auraenglish.practice.helper.PracticeTab
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// Danh sách đề luyện nghe — đọc realtime từ Firestore `listening_exams` và lọc/ưu tiên theo trình độ CEFR
class ListeningExamListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListeningExamListBinding
    private lateinit var adapter: ListeningExamAdapter
    private val repository = ListeningFirestoreRepository()
    private var listener: ListenerRegistration? = null
    private var rawExams: List<ListeningExam> = emptyList()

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
                    UserFacingError.toastIfUserAction(
                        this@ListeningExamListActivity,
                        err,
                        "Không mở được bài nghe"
                    )
                }
            }
        }
        binding.examList.layoutManager = LinearLayoutManager(this)
        binding.examList.adapter = adapter
        binding.examList.setHasFixedSize(true)

        PracticeNavHelper.bind(this, binding.bottomNavInclude, PracticeTab.PRACTICE)
        syncUserCefrFromFirestore()
        observeExams()
    }

    private fun syncUserCefrFromFirestore() {
        val session = SessionManager(this)
        val uid = FirebaseProvider.currentUid() ?: session.getUid() ?: return
        lifecycleScope.launch {
            try {
                val doc = FirebaseProvider.db.collection(FirestoreCollections.USERS).document(uid).get().await()
                val level = doc.getString("cefrLevel").orEmpty().trim().uppercase()
                if (level.isNotBlank()) {
                    session.saveCefrLevel(level)
                    applyRecommendationFilter()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun observeExams() {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        listener = repository.observeListeningExams(
            uid = uid,
            onUpdate = { exams ->
                rawExams = exams.toList()
                applyRecommendationFilter()
            },
            onError = { err ->
                UserFacingError.silent("listening_list", err)
                rawExams = emptyList()
                adapter.submitList(emptyList())
                binding.tvEmpty.isVisible = true
            }
        )
    }

    private fun applyRecommendationFilter() {
        val userCefr = SessionManager(this).getCefrLevel()
        val recommended = CefrRecommendationHelper.filterAndSort(rawExams, userCefr) {
            CefrRecommendationHelper.resolveLevel(it.cefrLevel, "${it.title} ${it.meta}")
        }
        adapter.submitList(recommended.toList())
        binding.tvEmpty.isVisible = recommended.isEmpty()
    }

    override fun onDestroy() {
        listener?.remove()
        super.onDestroy()
    }
}
