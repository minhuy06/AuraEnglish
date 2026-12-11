package com.example.auraenglish.practice.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.practice.data.ExamStatus
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticeQuestion
import com.example.auraenglish.practice.data.PracticeSampleData
import com.google.firebase.firestore.ListenerRegistration

// Đếm chip bookmark
data class BookmarkChipCounts(
    val all: Int,
    val todo: Int,
    val done: Int
)

// VM câu đã đánh dấu — đồng bộ realtime từ Firestore `user_bookmarks`
class PracticeBookmarkedViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = PracticeFirestoreRepository()
    private val sessionManager = SessionManager(application)
    private var remoteBookmarks: List<PracticeQuestion> = emptyList()
    private var listener: ListenerRegistration? = null

    private val _filter = MutableLiveData(ExamStatus.ALL)
    val filter: LiveData<ExamStatus> = _filter

    private val _searchQuery = MutableLiveData("")
    val searchQuery: LiveData<String> = _searchQuery

    private val _questions = MutableLiveData<List<PracticeQuestion>>(emptyList())
    val questions: LiveData<List<PracticeQuestion>> = _questions

    private val _chipCounts = MutableLiveData(BookmarkChipCounts(0, 0, 0))
    val chipCounts: LiveData<BookmarkChipCounts> = _chipCounts

    init {
        val uid = FirebaseProvider.currentUid() ?: sessionManager.getUid()
        listener = repository.observeBookmarks(
            uid = uid,
            onUpdate = { list ->
                remoteBookmarks = list
                refresh()
            },
            onError = { refresh() }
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
        val source = if (remoteBookmarks.isNotEmpty()) {
            remoteBookmarks
        } else {
            PracticeSampleData.flaggedQuestions(ExamStatus.ALL)
        }
        val todoList = source.filter { !it.isAnswered }
        val doneList = source.filter { it.isAnswered }

        _chipCounts.value = BookmarkChipCounts(
            all = source.size,
            todo = todoList.size,
            done = doneList.size
        )

        val status = _filter.value ?: ExamStatus.ALL
        val base = when (status) {
            ExamStatus.TODO -> todoList
            ExamStatus.DONE -> doneList
            else -> source
        }
        val query = _searchQuery.value.orEmpty()
        val data = base.filter { q ->
            if (query.isBlank()) true
            else {
                val s = query.lowercase()
                q.stem.lowercase().contains(s) ||
                    q.tag.lowercase().contains(s) ||
                    q.number.toString() == query
            }
        }
        _questions.value = data
    }

    override fun onCleared() {
        listener?.remove()
        super.onCleared()
    }
}
