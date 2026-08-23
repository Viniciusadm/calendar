package com.archieapps.calendar.feature.pending

import androidx.activity.compose.BackHandler
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.net.CalendarApi
import com.archieapps.calendar.core.net.Connectivity
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.components.showBriefly
import com.archieapps.calendar.feature.auth.AccessCodeSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingHost(
    repository: CalendarRepository,
    api: CalendarApi,
    snackbar: SnackbarHostState,
    onLeave: () -> Unit,
) {
    val colors = LocalChronicle.current
    val context = LocalContext.current
    val connectivity = remember(context) { Connectivity(context) }

    val viewModel: PendingViewModel = viewModel(
        key = "pending",
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                PendingViewModel(repository, api, connectivity) as T
        }
    )

    val state by viewModel.state.collectAsState()

    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showBriefly(it)
            viewModel.dismissNotice()
        }
    }

    BackHandler { onLeave() }

    PendingScreen(
        state = state,
        onBack = onLeave,
        onSendNow = viewModel::sendNow,
        onAskCode = viewModel::askForCode,
        onRetry = viewModel::retry,
        onDiscard = viewModel::discard,
    )

    if (state.askCode) {
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissCodePrompt,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface,
        ) {
            AccessCodeSheet(
                submitting = state.unlocking,
                error = state.unlockError,
                onSubmit = viewModel::submitCode,
                onDismiss = viewModel::dismissCodePrompt,
            )
        }
    }
}
