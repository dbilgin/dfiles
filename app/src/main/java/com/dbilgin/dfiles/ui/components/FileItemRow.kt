package com.dbilgin.dfiles.ui.components

import android.graphics.Bitmap
import android.graphics.Point
import android.os.Build
import android.provider.DocumentsContract
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.dbilgin.dfiles.data.storage.TreePath
import com.dbilgin.dfiles.data.storage.connectedRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.util.MimeTypeUtils
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileItemRow(
    fileItem: FileItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val backgroundColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .semantics { if (isSelectionMode) selected = isSelected }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Keep the thumbnail and text in place while selecting.
        Box(Modifier.size(48.dp)) {
            FileThumbnail(fileItem)
            if (isSelectionMode) {
                SelectionIndicator(isSelected, Modifier.align(Alignment.BottomEnd).offset(5.dp, 5.dp))
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        // File info
        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = fileItem.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = fileItem.formattedDate,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!fileItem.isDirectory) {
                    Text(
                        text = fileItem.formattedSize,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun FileThumbnail(fileItem: FileItem) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        ItemPreview(fileItem, 28.dp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileItemGrid(
    fileItem: FileItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val backgroundColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { if (isSelectionMode) selected = isSelected }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        colors = CardDefaults.cardColors(containerColor = backgroundColor)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                ItemPreview(fileItem, 48.dp)

                if (isSelectionMode) {
                    SelectionIndicator(isSelected, Modifier.align(Alignment.TopEnd).padding(6.dp))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = fileItem.name,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SelectionIndicator(checked: Boolean, modifier: Modifier) {
    Icon(
        imageVector = if (checked) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        modifier = modifier.size(24.dp).background(MaterialTheme.colorScheme.surface, CircleShape)
    )
}

@Composable
private fun ItemPreview(item: FileItem, iconSize: Dp) {
    if (item.path.connectedRoot() == null && (item.isImage || item.isVideo)) {
        AsyncImage(File(item.path), item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        return
    }
    if (item.hasThumbnail && item.path.startsWith("saf://")) {
        val resolver = LocalContext.current.contentResolver
        val preview by produceState<Bitmap?>(null, item.path, item.lastModified) {
            value = null
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = TreePath.document(item.path)
                    if (Build.VERSION.SDK_INT >= 29) resolver.loadThumbnail(uri, Size(320, 320), null)
                    else {
                        @Suppress("DEPRECATION")
                        DocumentsContract.getDocumentThumbnail(resolver, uri, Point(320, 320), null)
                    }
                }.getOrNull()
            }
        }
        preview?.let {
            Image(it.asImageBitmap(), item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            return
        }
    }
    Icon(MimeTypeUtils.getFileIcon(item), null, Modifier.size(iconSize),
        tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}
