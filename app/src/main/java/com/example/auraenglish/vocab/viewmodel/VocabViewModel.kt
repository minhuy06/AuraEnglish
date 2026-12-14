package com.example.auraenglish.vocab.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.vocab.data.CustomTopicUiModel
import com.example.auraenglish.vocab.data.VocabFilter
import com.example.auraenglish.vocab.data.VocabSessionStore
import com.example.auraenglish.vocab.data.VocabWordUiModel
import com.example.auraenglish.vocab.repository.VocabRepository
import kotlinx.coroutines.launch

data class TopicDetailUiState(
    val topic: CustomTopicUiModel,
    val filter: VocabFilter = VocabFilter.ALL,
    val filteredWords: List<VocabWordUiModel> = emptyList(),
    val allCount: Int = 0,
    val unlearnedCount: Int = 0,
    val learnedCount: Int = 0
)

data class FlashcardSessionState(
    val topicId: String,
    val topicTitle: String,
    val words: List<VocabWordUiModel>,
    val isRemoteTopic: Boolean,
    val autoPronounce: Boolean
)

class VocabViewModel(
    private val repository: VocabRepository = VocabRepository()
) : ViewModel() {

    private val _topics = MutableLiveData<List<CustomTopicUiModel>>()
    val topics: LiveData<List<CustomTopicUiModel>> = _topics

    private val _detailState = MutableLiveData<TopicDetailUiState>()
    val detailState: LiveData<TopicDetailUiState> = _detailState

    private val _loadState = MutableLiveData<UiState<Unit>>(UiState.Idle)
    val loadState: LiveData<UiState<Unit>> = _loadState

    private val _actionState = MutableLiveData<UiState<String>>(UiState.Idle)
    val actionState: LiveData<UiState<String>> = _actionState

    private val _flashcardSession = MutableLiveData<UiState<FlashcardSessionState>>(UiState.Idle)
    val flashcardSession: LiveData<UiState<FlashcardSessionState>> = _flashcardSession

    private var allTopics: MutableList<CustomTopicUiModel> = mutableListOf()
    private var topicQuery: String = ""

    private var activeTopicId: String = ""
    private var activeTopic: CustomTopicUiModel? = null
    private var activeWords: MutableList<VocabWordUiModel> = mutableListOf()
    private var wordQuery: String = ""
    private var activeFilter: VocabFilter = VocabFilter.ALL

    fun allTopicsSnapshot(): List<CustomTopicUiModel> = allTopics.toList()

    fun loadTopics() {
        _loadState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.getTopics()
            result.fold(
                onSuccess = { list ->
                    allTopics = list.toMutableList()
                    emitFilteredTopics()
                    _loadState.value = UiState.Success(Unit)
                },
                onFailure = { err ->
                    _loadState.value = UiState.Error(err.message ?: "Không thể tải danh sách chủ đề.")
                }
            )
        }
    }

    fun setTopicSearchQuery(query: String) {
        topicQuery = query
        emitFilteredTopics()
    }

    fun createTopic(name: String, onCreated: ((CustomTopicUiModel) -> Unit)? = null) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return

        _actionState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.createTopic(cleanName)
            result.fold(
                onSuccess = { created ->
                    allTopics.add(0, created)
                    emitFilteredTopics()
                    _actionState.value = UiState.Success("Đã tạo chủ đề \"$cleanName\"")
                    onCreated?.invoke(created)
                },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể tạo chủ đề mới.")
                }
            )
        }
    }

    fun renameTopic(topicId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) return

        _actionState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.renameTopic(topicId, cleanName)
            result.fold(
                onSuccess = {
                    val idx = allTopics.indexOfFirst { it.id == topicId }
                    if (idx >= 0) {
                        allTopics[idx] = allTopics[idx].copy(name = cleanName)
                    }
                    if (activeTopicId == topicId) {
                        activeTopic = activeTopic?.copy(name = cleanName)
                        emitTopicDetail()
                    }
                    emitFilteredTopics()
                    _actionState.value = UiState.Success("Đã đổi tên thành \"$cleanName\"")
                },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể đổi tên chủ đề.")
                }
            )
        }
    }

    fun deleteTopic(topicId: String, topicName: String = "") {
        _actionState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.deleteTopic(topicId)
            result.fold(
                onSuccess = {
                    allTopics.removeAll { it.id == topicId }
                    emitFilteredTopics()
                    val msg = if (topicName.isNotBlank()) {
                        "Đã xóa chủ đề \"$topicName\""
                    } else {
                        "Đã xóa chủ đề"
                    }
                    _actionState.value = UiState.Success(msg)
                },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể xóa chủ đề.")
                }
            )
        }
    }

    fun loadTopicDetail(topicId: String) {
        activeTopicId = topicId
        _loadState.value = UiState.Loading
        viewModelScope.launch {
            if (allTopics.isEmpty()) {
                repository.getTopics().onSuccess { list ->
                    allTopics = list.toMutableList()
                    emitFilteredTopics()
                }
            }

            val result = repository.getTopicWithWords(topicId)
            result.fold(
                onSuccess = { data ->
                    if (data == null) {
                        _loadState.value = UiState.Error("Chủ đề không tồn tại hoặc đã bị xóa.")
                    } else {
                        activeTopic = data.topic
                        activeWords = data.words.toMutableList()
                        syncTopicInCache(data.topic)
                        emitTopicDetail()
                        _loadState.value = UiState.Success(Unit)
                    }
                },
                onFailure = { err ->
                    _loadState.value = UiState.Error(err.message ?: "Không thể tải chi tiết chủ đề.")
                }
            )
        }
    }

    fun setWordSearchQuery(query: String) {
        wordQuery = query
        emitTopicDetail()
    }

    fun setWordFilter(filter: VocabFilter) {
        activeFilter = filter
        emitTopicDetail()
    }

    fun addWord(
        topicId: String,
        word: String,
        meaning: String,
        phonetic: String,
        posTag: String,
        example: String = ""
    ) {
        _actionState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.addWord(
                topicId = topicId,
                word = word,
                meaning = meaning,
                phonetic = phonetic,
                posTag = posTag,
                example = example
            )
            result.fold(
                onSuccess = { added ->
                    if (activeTopicId == topicId) {
                        activeWords.add(0, added)
                        recalculateActiveTopicCounts()
                        emitTopicDetail()
                    } else {
                        val idx = allTopics.indexOfFirst { it.id == topicId }
                        if (idx >= 0) {
                            val current = allTopics[idx]
                            allTopics[idx] = current.copy(wordCount = current.wordCount + 1)
                            emitFilteredTopics()
                        }
                    }
                    _actionState.value = UiState.Success("Đã thêm từ \"${added.word}\"")
                },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể thêm từ vựng mới.")
                }
            )
        }
    }

    fun deleteWord(word: VocabWordUiModel) {
        _actionState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.deleteWord(word.topicId, word.id)
            result.fold(
                onSuccess = {
                    if (activeTopicId == word.topicId) {
                        activeWords.removeAll { it.id == word.id }
                        recalculateActiveTopicCounts()
                        emitTopicDetail()
                    }
                    _actionState.value = UiState.Success("Đã xóa từ \"${word.word}\"")
                },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể xóa từ vựng.")
                }
            )
        }
    }

    fun toggleWordLearned(word: VocabWordUiModel) {
        val nextLearned = !word.isLearned
        viewModelScope.launch {
            val result = repository.updateWordSrs(
                topicId = word.topicId,
                wordId = word.id,
                learned = nextLearned
            )
            result.fold(
                onSuccess = { newSrsLevel ->
                    val idx = activeWords.indexOfFirst { it.id == word.id }
                    if (idx >= 0) {
                        activeWords[idx] = activeWords[idx].copy(
                            isLearned = nextLearned,
                            srsLevel = newSrsLevel
                        )
                        recalculateActiveTopicCounts()
                        emitTopicDetail()
                    }
                },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể cập nhật trạng thái từ.")
                }
            )
        }
    }

    /**
     * Tải phiên học Flashcard: ưu tiên dữ liệu thật từ Firestore;
     * nếu `topicId` là khóa mẫu hệ thống từ Dashboard (`t_office`, `t_comm`), fallback sang `VocabSessionStore`.
     */
    fun loadFlashcardSession(topicId: String, fallbackTitle: String = "") {
        _flashcardSession.value = UiState.Loading
        viewModelScope.launch {
            val autoPronounce = repository.isAutoPronounceEnabled()
            val result = repository.getTopicWithWords(topicId)
            result.fold(
                onSuccess = { data ->
                    if (data != null) {
                        val title = fallbackTitle.takeIf { it.isNotBlank() } ?: data.topic.name
                        _flashcardSession.value = UiState.Success(
                            FlashcardSessionState(
                                topicId = topicId,
                                topicTitle = title,
                                words = data.words,
                                isRemoteTopic = true,
                                autoPronounce = autoPronounce
                            )
                        )
                    } else {
                        val localWords = VocabSessionStore.getWordsByTopic(topicId)
                        val title = fallbackTitle.takeIf { it.isNotBlank() }
                            ?: VocabSessionStore.getTopicById(topicId)?.name.orEmpty()
                        _flashcardSession.value = UiState.Success(
                            FlashcardSessionState(
                                topicId = topicId,
                                topicTitle = title,
                                words = localWords,
                                isRemoteTopic = false,
                                autoPronounce = autoPronounce
                            )
                        )
                    }
                },
                onFailure = { err ->
                    val localWords = VocabSessionStore.getWordsByTopic(topicId)
                    if (localWords.isNotEmpty()) {
                        val title = fallbackTitle.takeIf { it.isNotBlank() }
                            ?: VocabSessionStore.getTopicById(topicId)?.name.orEmpty()
                        _flashcardSession.value = UiState.Success(
                            FlashcardSessionState(
                                topicId = topicId,
                                topicTitle = title,
                                words = localWords,
                                isRemoteTopic = false,
                                autoPronounce = autoPronounce
                            )
                        )
                    } else {
                        _flashcardSession.value = UiState.Error(
                            err.message ?: "Không thể tải danh sách thẻ Flashcard."
                        )
                    }
                }
            )
        }
    }

    fun submitFlashcardDecision(
        word: VocabWordUiModel,
        learned: Boolean,
        isRemoteTopic: Boolean
    ) {
        if (!isRemoteTopic) {
            VocabSessionStore.setWordLearned(word.id, learned)
            return
        }

        viewModelScope.launch {
            val result = repository.updateWordSrs(
                topicId = word.topicId,
                wordId = word.id,
                learned = learned
            )
            result.onFailure { err ->
                _actionState.value = UiState.Error(err.message ?: "Không thể đồng bộ tiến độ thẻ.")
            }
        }
    }

    fun completeFlashcardSession(
        topicId: String,
        onCompleted: ((awardedPoints: Int) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = repository.recordStudySessionReward(topicId)
            val awarded = result.getOrDefault(false)
            onCompleted?.invoke(if (awarded) VocabRepository.VOCAB_SESSION_POINTS else 0)
        }
    }

    fun resetLoadState() {
        _loadState.value = UiState.Idle
    }

    fun resetActionState() {
        _actionState.value = UiState.Idle
    }

    private fun emitFilteredTopics() {
        val q = topicQuery.trim()
        _topics.value = if (q.isBlank()) {
            allTopics.toList()
        } else {
            allTopics.filter { it.name.contains(q, ignoreCase = true) }
        }
    }

    private fun recalculateActiveTopicCounts() {
        val current = activeTopic ?: return
        val updated = current.copy(
            wordCount = activeWords.size,
            learnedCount = activeWords.count { it.isLearned }
        )
        activeTopic = updated
        syncTopicInCache(updated)
    }

    private fun syncTopicInCache(updated: CustomTopicUiModel) {
        val idx = allTopics.indexOfFirst { it.id == updated.id }
        if (idx >= 0) {
            allTopics[idx] = updated
            emitFilteredTopics()
        }
    }

    private fun emitTopicDetail() {
        val topic = activeTopic ?: return
        val q = wordQuery.trim()

        val filtered = activeWords.filter { item ->
            val matchFilter = when (activeFilter) {
                VocabFilter.ALL -> true
                VocabFilter.UNLEARNED -> !item.isLearned
                VocabFilter.LEARNED -> item.isLearned
            }
            val matchQuery = q.isBlank() ||
                item.word.contains(q, ignoreCase = true) ||
                item.meaning.contains(q, ignoreCase = true)
            matchFilter && matchQuery
        }

        _detailState.value = TopicDetailUiState(
            topic = topic,
            filter = activeFilter,
            filteredWords = filtered,
            allCount = activeWords.size,
            unlearnedCount = activeWords.count { !it.isLearned },
            learnedCount = activeWords.count { it.isLearned }
        )
    }
}
