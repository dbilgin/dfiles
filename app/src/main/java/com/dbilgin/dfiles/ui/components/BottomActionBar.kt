package com.dbilgin.dfiles.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.storage.connectedRoot
import com.dbilgin.dfiles.util.FileUtils

private enum class MenuPanel { QUICK, MORE, DETAILS, DELETE, RENAME, OPEN_WITH }

@Composable
fun SelectionActionBar(
    items: List<FileItem>,
    onClear: () -> Unit,
    onOpen: (FileItem) -> Unit,
    onRename: (FileItem, String) -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDelete: () -> Unit,
    onRemoteShare: (() -> Unit)? = null,
    onRemoteOpenWith: (() -> Unit)? = null
) {
    if (items.isEmpty()) return
    val context = LocalContext.current
    val single = items.singleOrNull()
    val title = single?.name ?: "${items.size} selected"
    var panel by remember(items) { mutableStateOf(MenuPanel.QUICK) }
    val dismiss = { panel = MenuPanel.QUICK }

    fun share() {
        if (items.any { it.path.connectedRoot() != null }) onRemoteShare?.invoke()
        else FileUtils.shareFiles(context, items)
        onClear()
    }

    fun open(item: FileItem) {
        onClear()
        onOpen(item)
    }

    QuickActionBar(
        name = title,
        onOpen = single?.let { { open(it) } },
        onDetails = { panel = MenuPanel.DETAILS },
        onShare = ::share,
        onDelete = if (items.all { it.canDelete }) ({ panel = MenuPanel.DELETE }) else null,
        onMore = { panel = MenuPanel.MORE }
    )

    when (panel) {
        MenuPanel.QUICK -> Unit
        MenuPanel.MORE -> FileActionsSheet(
            items = items,
            onDismiss = dismiss,
            onOpen = ::open,
            onOpenWith = {
                if (single?.path?.connectedRoot() != null) {
                    onClear()
                    onRemoteOpenWith?.invoke()
                } else panel = MenuPanel.OPEN_WITH
            },
            onRename = { panel = MenuPanel.RENAME },
            onCopy = onCopy,
            onCut = onCut,
            onDelete = { panel = MenuPanel.DELETE },
            onShare = ::share,
            onDetails = { panel = MenuPanel.DETAILS }
        )
        MenuPanel.DETAILS -> if (single != null) {
            FileDetailsDialog(single, dismiss)
        } else {
            SelectionDetailsDialog(items, dismiss)
        }
        MenuPanel.DELETE -> DeleteConfirmationDialog(
            itemCount = items.size,
            itemName = single?.name,
            onDismiss = dismiss,
            onConfirm = onDelete
        )
        MenuPanel.RENAME -> if (single != null) RenameDialog(
            currentName = single.name,
            onDismiss = dismiss,
            onRename = {
                onRename(single, it)
                onClear()
            }
        )
        MenuPanel.OPEN_WITH -> if (single != null) OpenWithSheet(single, dismiss)
    }
}

@Composable
private fun QuickActionBar(
    name: String,
    onOpen: (() -> Unit)?,
    onDetails: () -> Unit,
    onShare: () -> Unit,
    onDelete: (() -> Unit)?,
    onMore: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .semantics { paneTitle = "Actions for $name" },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp
        ) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                if (onOpen != null) QuickAction(Icons.Outlined.OpenInNew, "Open", onOpen)
                QuickAction(Icons.Outlined.Info, "Details", onDetails)
                QuickAction(Icons.Outlined.Share, "Share", onShare)
                if (onDelete != null) QuickAction(Icons.Outlined.Delete, "Delete", onDelete)
                QuickAction(Icons.Outlined.MoreVert, "More", onMore)
            }
        }
    }
}

@Composable
private fun RowScope.QuickAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick)
            .height(64.dp).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null)
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
