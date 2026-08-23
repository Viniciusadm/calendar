package com.archieapps.calendar.feature.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.data.RefreshOutcome
import com.archieapps.calendar.core.net.AccessCode
import com.archieapps.calendar.core.net.ApiResult
import com.archieapps.calendar.core.net.CalendarApi
import com.archieapps.calendar.core.net.CategoryDto
import com.archieapps.calendar.core.net.jsonOf
import com.archieapps.calendar.core.outbox.FlushReport
import com.archieapps.calendar.core.outbox.OutboxKind
import com.archieapps.calendar.core.outbox.OutboxLane
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CategoriesState(
    val items: List<CategoryDto> = emptyList(),
    val loading: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val draft: CategoryDraft? = null,
    val pendingDelete: CategoryDto? = null,
    val dirty: Boolean = false,
    val unauthorized: Boolean = false,
    val askCode: Boolean = false,
    val unlocking: Boolean = false,
    val unlockError: String? = null,
    val offline: Boolean = false,
    val queued: Int = 0,
) {
    val reassignTargets: List<CategoryDto>
        get() = items.filter { it.active && it.id != pendingDelete?.id }
}

class CategoriesViewModel(
    private val repository: CalendarRepository,
    private val api: CalendarApi,
) : ViewModel() {
    private val _state = MutableStateFlow(CategoriesState())
    val state: StateFlow<CategoriesState> = _state.asStateFlow()

    private var reorderJob: Job? = null

    init {
        viewModelScope.launch {
            repository.observeCategories().collect { rows -> _state.update { it.copy(items = rows) } }
        }
        viewModelScope.launch {
            repository.observeOutbox().collect { items ->
                _state.update { it.copy(queued = items.count { row -> row.kind.startsWith(CATEGORY) }) }
            }
        }
    }

    fun enter() {
        _state.update { it.copy(dirty = false) }
        load()
    }

    fun load() {
        _state.update { it.copy(loading = it.items.isEmpty(), error = null) }

        viewModelScope.launch {
            val outcome = repository.refreshCategories()

            _state.update { current ->
                current.copy(
                    loading = false,
                    offline = outcome is RefreshOutcome.Offline,
                    error = when {
                        current.items.isNotEmpty() -> null
                        outcome is RefreshOutcome.Offline -> "Sem conexão com o servidor."
                        outcome is RefreshOutcome.Failed -> outcome.message
                        else -> null
                    },
                    unauthorized = current.unauthorized || outcome is RefreshOutcome.Unauthorized,
                )
            }
        }
    }

    fun newCategory() = _state.update { it.copy(draft = CategoryDraft(), error = null) }

    fun edit(category: CategoryDto) =
        _state.update { it.copy(draft = CategoryDraft.from(category), error = null) }

    fun updateDraft(transform: (CategoryDraft) -> CategoryDraft) {
        _state.update { current -> current.draft?.let { current.copy(draft = transform(it)) } ?: current }
    }

    fun closeDraft() = _state.update { it.copy(draft = null) }

    fun save() {
        val draft = _state.value.draft ?: return
        if (!draft.canSave) return

        _state.update { it.copy(saving = true, error = null) }

        val id = draft.id

        viewModelScope.launch {
            val report = if (id == null) {
                repository.category(
                    kind = OutboxKind.CreateCategory,
                    method = "POST",
                    path = "/api/calendar/categories",
                    payload = draft.toPayload(),
                    label = "Criar categoria \"${draft.name}\"",
                )
            } else {
                repository.category(
                    kind = OutboxKind.UpdateCategory,
                    method = "PUT",
                    path = "/api/calendar/categories/$id",
                    payload = draft.toPayload(),
                    label = "Editar categoria \"${draft.name}\"",
                )
            }

            finish(report, if (draft.isEditing) "Categoria atualizada." else "Categoria criada.") {
                _state.update { it.copy(draft = null) }
            }
        }
    }

    fun toggleArchive(category: CategoryDto) {
        _state.update { it.copy(saving = true, draft = null, error = null) }

        viewModelScope.launch {
            val active = !category.active

            val report = repository.category(
                kind = OutboxKind.ArchiveCategory,
                method = "PATCH",
                path = "/api/calendar/categories/${category.id}/archive",
                payload = jsonOf("active" to active),
                label = if (active) "Reativar \"${category.name}\"" else "Arquivar \"${category.name}\"",
            )

            finish(report, if (active) "Categoria reativada." else "Categoria arquivada.")
        }
    }

    fun askDelete(category: CategoryDto) =
        _state.update { it.copy(pendingDelete = category, draft = null, error = null) }

    fun dismissDelete() = _state.update { it.copy(pendingDelete = null) }

    fun confirmDelete(reassignTo: Int?) {
        val category = _state.value.pendingDelete ?: return

        _state.update { it.copy(saving = true, pendingDelete = null, error = null) }

        viewModelScope.launch {
            val report = repository.category(
                kind = OutboxKind.DeleteCategory,
                method = "DELETE",
                path = "/api/calendar/categories/${category.id}",
                query = reassignTo?.let { mapOf("reassignTo" to it.toString()) } ?: mapOf("force" to "1"),
                label = "Remover categoria \"${category.name}\"",
            )

            finish(report, "Categoria removida.")
        }
    }

    fun move(index: Int, delta: Int) {
        val items = _state.value.items
        val target = index + delta

        if (index !in items.indices || target !in items.indices) return

        val reordered = items.toMutableList().apply { add(target, removeAt(index)) }

        _state.update { it.copy(items = reordered, error = null) }

        val previous = reorderJob

        reorderJob = viewModelScope.launch {
            previous?.join()

            val report = repository.reorderCategories(reordered.map { it.id })

            _state.update {
                it.copy(
                    dirty = true,
                    askCode = it.askCode || report?.needsCode == true,
                    unauthorized = it.unauthorized || report?.sessionLost == true,
                )
            }
        }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun dismissCodePrompt() = _state.update { it.copy(askCode = false, unlockError = null) }

    fun submitCode(code: String) {
        _state.update { it.copy(unlocking = true, unlockError = null) }

        viewModelScope.launch {
            when (val result = api.validateCode(code)) {
                is ApiResult.Ok -> {
                    AccessCode.remember(code)
                    _state.update { it.copy(unlocking = false, askCode = false) }
                    repository.flush(OutboxLane.Gated)
                    load()
                }

                is ApiResult.Failure ->
                    _state.update { it.copy(unlocking = false, unlockError = result.message) }
            }
        }
    }

    private fun finish(report: FlushReport?, success: String, onOk: () -> Unit = {}) {
        if (report == null) {
            _state.update { it.copy(saving = false) }

            return
        }

        onOk()

        _state.update {
            it.copy(
                saving = false,
                notice = success,
                dirty = true,
                askCode = it.askCode || report.needsCode,
                unauthorized = it.unauthorized || report.sessionLost,
            )
        }

        load()
    }

    private companion object {
        const val CATEGORY = "Category"
    }
}
