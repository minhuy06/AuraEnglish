package com.example.auraenglish.practice.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.practice.data.ExamStatus
import com.example.auraenglish.practice.data.PracticeExam
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticeSampleData
import com.google.firebase.firestore.ListenerRegistration

// VM danh sách đề Luyện tập — đọc realtime từ Firestore (đề miễn phí + đề đã mua)
class PracticeExamListViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = PracticeFirestoreRepository()
    private val sessionManager = SessionManager(application)
    private var remoteExams: List<PracticeExam> = emptyList()
    private var remoteLoaded = false
    private var listener: ListenerRegistration? = null

    private val _filter = MutableLiveData(ExamStatus.ALL)
    val filter: LiveData<ExamStatus> = _filter

    private val _searchQuery = MutableLiveData("")
    val searchQuery: LiveData<String> = _searchQuery

    private val _exams = MutableLiveData<List<PracticeExam>>(emptyList())
    val exams: LiveData<List<PracticeExam>> = _exams

    init {
        startObserving()
    }

    private fun startObserving() {
        val uid = FirebaseProvider.currentUid() ?: sessionManager.getUid()
        listener?.remove()
        listener = repository.observePracticeExams(
            uid = uid,
            onUpdate = { list ->
                remoteLoaded = true
                remoteExams = list
                refresh()
            },
            onError = {
                refresh()
            }
        )
    }

    fun setFilter(status: ExamStatus) {
        _filter.value = status
        refresh()
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query.trim()
        refresh()
    }

    fun clearSearch() {
        _searchQuery.value = ""
        refresh()
    }

    fun refresh() {
        val status = _filter.value ?: ExamStatus.ALL
        val query = _searchQuery.value.orEmpty()
        val source = if (remoteLoaded) remoteExams else PracticeSampleData.exams
        val byStatus = if (status == ExamStatus.ALL) source else source.filter { it.status == status }
        val data = byStatus.filter { exam ->
            if (query.isBlank()) true
            else {
                val q = query.lowercase()
                exam.title.lowercase().contains(q) ||
                    exam.meta.lowercase().contains(q)
            }
        }
        _exams.value = data
    }

    override fun onCleared() {
        listener?.remove()
        super.onCleared()
    }
}
