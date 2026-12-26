package app.plain.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plain.R
import app.plain.core.AppItem

/** A folder, open: the same words as on home, one level down. */
@Composable
fun FolderCard(folder: AppItem, onOpen: (AppItem) -> Unit, onOptions: (AppItem) -> Unit, onChoose: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val apps = folder.inside.orEmpty()
    Column(Modifier.fillMaxWidth()) {
        Label(folder.name, Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 6.dp), size = Type.note, color = Ink.dim)
        apps.forEach { app ->
            val source = remember { MutableInteractionSource() }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).pressFade(source)
                    .combinedClickable(
                        source, null, onLongClickLabel = stringResource(R.string.options),
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onOptions(app) },
                    ) { onOpen(app) }
                    .padding(horizontal = Grid.edge),
                verticalAlignment = Alignment.CenterVertically,
            ) { Label(app.name, size = Type.app) }
        }
        if (apps.isEmpty()) Note(stringResource(R.string.empty_folder))
        Spacer(Modifier.height(8.dp))
        Hairline()
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).quietClick(onClick = onChoose), Alignment.Center) {
            Label(stringResource(R.string.choose_apps), size = Type.note, color = Ink.dim)
        }
    }
}

@Composable
fun FolderMenu(folder: AppItem, onChoose: () -> Unit, onBlock: (() -> Unit)?, onRename: () -> Unit, onRemove: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        CardTitle(folder.name, Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 8.dp))
        MenuRow(stringResource(R.string.choose_apps), onClick = onChoose)
        if (onBlock != null) MenuRow(stringResource(R.string.block_for), onClick = onBlock)
        MenuRow(stringResource(R.string.rename), onClick = onRename)
        MenuRow(stringResource(R.string.remove_folder), onClick = onRemove)
    }
}
