package com.example.auraenglish.admin.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.admin.data.AdminCourseSkill
import com.example.auraenglish.admin.data.AdminCourseUiModel
import com.example.auraenglish.admin.repository.AdminCourseRepository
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

    private val repository = AdminCourseRepository(application)

    private val _state = MutableLiveData<AdminCourseListState>()
    val state: LiveData<AdminCourseListState> = _state

    private val _toast = MutableLiveData<String?>()
    val toast: LiveData<String?> = _toast

    private var activeFilter: AdminCourseSkill = AdminCourseSkill.ALL
    private var query: String = ""
    private var allCourses: List<AdminCourseUiModel> = emptyList()
    private var listener: ListenerRegistration? = null

    init {
        viewModelScope.launch {
            repository.ensureStarterCoursesSynced()
        }
        listener = repository.observeAllCourses(
            onUpdate = { courses ->
                allCourses = courses
                emitState()
            },
            onError = { message ->
                _toast.value = message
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
        viewModelScope.launch {
            val result = repository.createCourse(title, skill, cefrLevel, metaStats)
            _toast.value = result.fold(
                onSuccess = {
                    when (skill) {
                        AdminCourseSkill.LISTEN -> "Đã thêm khóa nghe \"$title\". Bấm Quản lý để thêm chủ đề."
                        AdminCourseSkill.VOCAB -> "Đã thêm khóa từ vựng \"$title\". Bấm Quản lý từ vựng để thêm từ."
                        AdminCourseSkill.GRAMMAR -> "Đã thêm khóa ngữ pháp \"$title\". Bấm Quản lý câu hỏi để thêm câu."
                        AdminCourseSkill.ALL -> "Đã thêm khóa học \"$title\""
                    }
                },
                onFailure = { err -> err.message ?: "Không thể thêm khóa học mới." }
            )
        }
    }

    fun updateCourse(
        course: AdminCourseUiModel,
        title: String,
        newSkill: AdminCourseSkill,
        cefrLevel: String,
        metaStats: String
    ) {
        viewModelScope.launch {
            val result = repository.updateCourse(
                courseId = course.id,
                oldSkill = course.skill,
                title = title,
                newSkill = newSkill,
                cefrLevel = cefrLevel,
                metaStats = metaStats
            )
            _toast.value = result.fold(
                onSuccess = { "Đã cập nhật khóa học \"$title\"" },
                onFailure = { err -> err.message ?: "Không thể cập nhật khóa học." }
            )
        }
    }

    fun setPublished(course: AdminCourseUiModel, published: Boolean) {
        viewModelScope.launch {
            val result = repository.setPublished(course.id, course.skill, published)
            _toast.value = result.fold(
                onSuccess = {
                    if (!published) {
                        "Đã ẩn khóa học \"${course.title}\""
                    } else if (course.skill == AdminCourseSkill.LISTEN) {
                        "Đã xuất bản. Học viên sẽ thấy các bài nghe đã có câu."
                    } else if (course.itemCount == 0) {
                        "Đã xuất bản \"${course.title}\". Hãy thêm nội dung bên trong để học viên thấy khóa này."
                    } else {
                        "Đã xuất bản khóa học \"${course.title}\""
                    }
                },
                onFailure = { err -> err.message ?: "Không thể cập nhật trạng thái hiển thị." }
            )
        }
    }

    fun deleteCourse(course: AdminCourseUiModel) {
        viewModelScope.launch {
            val result = repository.deleteCourse(course.id, course.skill)
            _toast.value = result.fold(
                onSuccess = { "Đã xóa khóa học \"${course.title}\"" },
                onFailure = { err -> err.message ?: "Không thể xóa khóa học." }
            )
        }
    }

    fun clearToast() {
        _toast.value = null
    }

    private fun emitState() {
        val q = query.trim()
        val filtered = allCourses.filter { item ->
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
            allCount = allCourses.size,
            vocabCount = allCourses.count { it.skill == AdminCourseSkill.VOCAB },
            grammarCount = allCourses.count { it.skill == AdminCourseSkill.GRAMMAR },
            listenCount = allCourses.count { it.skill == AdminCourseSkill.LISTEN }
        )
    }

    override fun onCleared() {
        listener?.remove()
        super.onCleared()
    }
}
