package com.example.auraenglish.practice.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.core.ui.UserFacingError
import com.example.auraenglish.databinding.ActivityPracticeSubExamListBinding
import com.example.auraenglish.practice.adapter.PracticeSubExamAdapter
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticeSession
import kotlinx.coroutines.launch

/** Màn danh sách đề con trong một bộ đề. */
class PracticeSubExamListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPracticeSubExamListBinding
    private lateinit var adapter: PracticeSubExamAdapter
    private val repository = PracticeFirestoreRepository()
    private var setId: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPracticeSubExamListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setId = intent.getStringExtra(PracticeSession.EXTRA_SET_ID)
            ?: intent.getStringExtra(PracticeSession.EXTRA_EXAM_ID)
            ?: PracticeSession.setId
        if (setId.isBlank()) {
            Toast.makeText(this, "Không có mã bộ đề", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.tvTitle.text = intent.getStringExtra(EXTRA_SET_TITLE).orEmpty().ifBlank { "Bộ đề" }
        binding.btnBack.setOnClickListener { finish() }

        adapter = PracticeSubExamAdapter { sub ->
            startActivity(
                Intent(this, PracticeExamOverviewActivity::class.java)
                    .putExtra(PracticeSession.EXTRA_SET_ID, sub.setId)
                    .putExtra(PracticeSession.EXTRA_SUB_EXAM_ID, sub.subExamId)
                    .putExtra(PracticeSession.EXTRA_EXAM_ID, sub.setId)
            )
        }
        binding.examList.layoutManager = LinearLayoutManager(this)
        binding.examList.adapter = adapter
        loadSubs()
    }

    override fun onResume() {
        super.onResume()
        if (setId.isNotBlank()) loadSubs()
    }

    private fun loadSubs() {
        lifecycleScope.launch {
            val uid = FirebaseProvider.currentUid() ?: SessionManager(this@PracticeSubExamListActivity).getUid()
            val result = repository.loadSubExams(setId, uid)
            result.onSuccess { list ->
                adapter.submitList(list)
                binding.tvEmpty.isVisible = list.isEmpty()
                binding.examList.isVisible = list.isNotEmpty()
            }.onFailure { err ->
                UserFacingError.silent("practice_sub_list", err)
                adapter.submitList(emptyList())
                binding.tvEmpty.isVisible = true
                binding.examList.isVisible = false
            }
        }
    }

    companion object {
        const val EXTRA_SET_TITLE = "extra_set_title"
    }
}
