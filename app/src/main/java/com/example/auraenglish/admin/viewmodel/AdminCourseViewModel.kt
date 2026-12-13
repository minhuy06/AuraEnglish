package com.example.auraenglish.admin.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.admin.data.AdminCourseContentRepository
import com.example.auraenglish.admin.data.AdminCourseSkill
import com.example.auraenglish.admin.data.AdminCourseStore
import com.example.auraenglish.admin.data.AdminCourseUiModel
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

data class AdminCourseListState(
    val filter: AdminCourseSkill = AdminCourseSkill.ALL,
    val courses: List<AdminCourseUiModel> = emptyList(),
    val allCount: Int = 0,
    val vocabCount: Int = 0,
    val grammarCount: Int = 0,
    val listenCount: Int = 0
)

class AdminCourseViewModel(application: Application) : AndroidViewModel(application) {

    private val listenRepository = AdminCourseContentRepository()
    private val _state = MutableLiveData<AdminCourseListState>()
    val state: LiveData<AdminCourseListState> = _state

    private val _toast = MutableLiveData<String?>()
    val toast: LiveData<String?> = _toast

    private var activeFilter: AdminCourseSkill = AdminCourseSkill.ALL
    private var query: String = ""
    private var listenCourses: List<AdminCourseUiModel> = emptyList()
    private var listener: ListenerRegistration? = null

    init {
        listener = listenRepository.observeListenCourses(
            onUpdate = { courses ->
                listenCourses = courses
                emitState()
            },
            onError = { error ->
                _toast.value = error.message ?: "Không tải được khóa luyện nghe"
                emitState()
            }
        )
        emitState()
    }

    fun setFilter(filter: AdminCourseSkill) {
        activeFilter = filter
        emitState()
    }

    fun setSearchQuery(text: String) {
        query = text
        emitState()
    }

    fun addCourse(title: String, skill: AdminCourseSkill, cefrLevel: String, metaStats: String) {
        if (skill == AdminCourseSkill.LISTEN) {
            viewModelScope.launch {
                val result = listenRepository.createCourse(title, cefrLevel)
                _toast.value = if (result.isSuccess) {
                    "Đã thêm khóa nghe. Bấm Quản lý để thêm chủ đề."
                } else {
                    result.exceptionOrNull()?.message ?: "Không thêm được khóa nghe"
                }
            }
            return
        }
        AdminCourseStore.addCourse(title, skill, cefrLevel, metaStats)
        emitState()
        _toast.value = "Đã thêm khóa \"$title\""
    }

    fun updateCourse(id: String, title: String, skill: AdminCourseSkill, cefrLevel: String, metaStats: String) {
        val isListen = listenCourses.any { it.id == id }
        if (skill == AdminCourseSkill.LISTEN || isListen) {
            viewModelScope.launch {
                when {
                    skill == AdminCourseSkill.LISTEN && isListen ->
                        listenRepository.updateCourse(id, title, cefrLevel)
                    skill == AdminCourseSkill.LISTEN -> {
                        AdminCourseStore.deleteCourse(id)
                        listenRepository.createCourse(title, cefrLevel)
                    }
                    else -> {
                        listenRepository.deleteCourse(id)
                        AdminCourseStore.addCourse(title, skill, cefrLevel, metaStats)
                        emitState()
                    }
                }
            }
            return
        }
        AdminCourseStore.updateCourse(id, title, skill, cefrLevel, metaStats)
        emitState()
    }

    fun setPublished(id: String, published: Boolean) {
        if (listenCourses.any { it.id == id }) {
            viewModelScope.launch { listenRepository.setPublished(id, published) }
            return
        }
        AdminCourseStore.setPublished(id, published)
        emitState()
    }

    fun deleteCourse(id: String) {
        if (listenCourses.any { it.id == id }) {
            viewModelScope.launch { listenRepository.deleteCourse(id) }
            return
        }
        AdminCourseStore.deleteCourse(id)
        emitState()
    }

    fun clearToast() {
        _toast.value = null
    }

    private fun emitState() {
        val all = listenCourses + AdminCourseStore.getAll().filter { it.skill != AdminCourseSkill.LISTEN }
        val q = query.trim()
        val filtered = all.filter { item ->
            val matchFilter = activeFilter == AdminCourseSkill.ALL || item.skill == activeFilter
            val matchQuery = q.isBlank() ||
                item.title.contains(q, ignoreCase = true) ||
                item.skillTag.contains(q, ignoreCase = true) ||
                item.metaStats.contains(q, ignoreCase = true)
            matchFilter && matchQuery
        }
        _state.value = AdminCourseListState(
            filter = activeFilter,
            courses = filtered,
            allCount = all.size,
            vocabCount = all.count { it.skill == AdminCourseSkill.VOCAB },
            grammarCount = all.count { it.skill == AdminCourseSkill.GRAMMAR },
            listenCount = all.count { it.skill == AdminCourseSkill.LISTEN }
        )
    }

    override fun onCleared() {
        listener?.remove()
        super.onCleared()
    }
}
