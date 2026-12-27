package com.archieapps.calendar.design.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.archieapps.calendar.design.EntryMeta
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.Space
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun OfflineNote(
    visible: Boolean,
    syncedAt: Long?,
    modifier: Modifier = Modifier,
    horizontal: Dp = 0.dp,
) {
    if (!visible) {
        return
    }

    val colors = LocalChronicle.current

    Column(modifier.fillMaxWidth().padding(horizontal = horizontal)) {
        Spacer(Modifier.height(Space.sm))

        Text(offlineCaption(syncedAt), style = EntryMeta, color = colors.slate)
    }
}

fun offlineCaption(syncedAt: Long?): String {
    if (syncedAt == null || syncedAt <= 0L) {
        return "Offline — sem dados guardados ainda"
    }

    val moment = Instant.ofEpochMilli(syncedAt).atZone(ZoneId.systemDefault())

    return "Offline — dados de ${clock.format(moment)}"
}
