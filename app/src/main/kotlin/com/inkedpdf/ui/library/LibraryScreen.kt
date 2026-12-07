package com.inkedpdf.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkedpdf.R
import com.inkedpdf.domain.model.*
import com.inkedpdf.ui.components.EInkButton
import com.inkedpdf.ui.components.EInkDivider
import com.inkedpdf.ui.theme.EInkColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onSelectTab: (LibraryTab) -> Unit,
    onToggleSort: () -> Unit,
    onPickSafFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRootFolder: (FolderEntry) -> Unit,
    onRemoveRootFolder: (String) -> Unit,
    onOpenSubfolder: (StorageEntry.Folder) -> Unit,
    onNavigateUp: () -> Unit,
    onNavigateToRoots: () -> Unit,
    onOpenDocument: (DocumentRef) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EInkColors.Background)
            .systemBarsPadding(),
    ) {
        // Top Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_inkedpdf_mark),
                contentDescription = "InkedPDF logo",
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = "InkedPDF",
                color = EInkColors.Foreground,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            EInkButton(text = "+ Folder", onClick = onPickSafFolder)
            EInkButton(
                text = if (state.sortOrder == SortOrder.NAME_ASC) "Sort: A-Z" else "Sort: Recent",
                onClick = onToggleSort,
            )
            EInkButton(text = "Settings", onClick = onOpenSettings)
        }

        EInkDivider()

        // Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EInkButton(
                text = "Recent (${state.recentDocuments.size})",
                selected = state.activeTab == LibraryTab.RECENT,
                onClick = { onSelectTab(LibraryTab.RECENT) },
                modifier = Modifier.weight(1f),
            )
            EInkButton(
                text = "Folders (${state.rootFolders.size})",
                selected = state.activeTab == LibraryTab.FOLDERS,
                onClick = { onSelectTab(LibraryTab.FOLDERS) },
                modifier = Modifier.weight(1f),
            )
        }

        EInkDivider()

        when (state.activeTab) {
            LibraryTab.RECENT -> RecentList(
                recents = state.recentDocuments,
                onOpenDocument = onOpenDocument,
            )
            LibraryTab.FOLDERS -> FoldersBrowser(
                state = state,
                onPickSafFolder = onPickSafFolder,
                onOpenRootFolder = onOpenRootFolder,
                onRemoveRootFolder = onRemoveRootFolder,
                onOpenSubfolder = onOpenSubfolder,
                onNavigateUp = onNavigateUp,
                onNavigateToRoots = onNavigateToRoots,
                onOpenDocument = onOpenDocument,
            )
        }
    }
}

@Composable
private fun RecentList(
    recents: List<RecentDocument>,
    onOpenDocument: (DocumentRef) -> Unit,
) {
    if (recents.isEmpty()) {
        EmptyStateBox(
            title = "No recent papers",
            subtitle = "Switch to Folders and tap '+ Folder' to select your synced Google Drive folder.",
        )
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(recents, key = { it.documentId.value }) { doc ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onOpenDocument(
                            DocumentRef(
                                id = doc.documentId,
                                uriOrPath = doc.uriOrPath,
                                displayName = doc.displayName,
                                isSafUri = doc.isSafUri,
                            ),
                        )
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = doc.displayName,
                        color = EInkColors.Foreground,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Page ${doc.lastPageIndex + 1} / ${doc.totalPages.coerceAtLeast(1)}  •  Opened ${formatDate(doc.lastOpenedEpochMs)}",
                        color = EInkColors.SecondaryBorder,
                        fontSize = 13.sp,
                    )
                }
                Text(
                    text = "OPEN →",
                    color = EInkColors.Foreground,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            EInkDivider()
        }
    }
}

@Composable
private fun FoldersBrowser(
    state: LibraryUiState,
    onPickSafFolder: () -> Unit,
    onOpenRootFolder: (FolderEntry) -> Unit,
    onRemoveRootFolder: (String) -> Unit,
    onOpenSubfolder: (StorageEntry.Folder) -> Unit,
    onNavigateUp: () -> Unit,
    onNavigateToRoots: () -> Unit,
    onOpenDocument: (DocumentRef) -> Unit,
) {
    if (state.breadcrumbs.isEmpty()) {
        if (state.rootFolders.isEmpty()) {
            EmptyStateBox(
                title = "No synced folders added",
                subtitle = "Tap '+ Folder' to pick the local folder kept synced with Google Drive.",
                actionLabel = "+ Add Synced Folder",
                onAction = onPickSafFolder,
            )
            return
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(state.rootFolders, key = { it.id }) { folder ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenRootFolder(folder) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "[DIR] ${folder.displayName}",
                            color = EInkColors.Foreground,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = folder.uriOrPath,
                            color = EInkColors.SecondaryBorder,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    EInkButton(
                        text = "Remove",
                        onClick = { onRemoveRootFolder(folder.id) },
                        minHeight = 36.dp,
                        fontSize = 12.sp,
                    )
                }
                EInkDivider()
            }
        }
        return
    }

    // Subfolder breadcrumb bar
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EInkButton(text = "← Up", onClick = onNavigateUp, minHeight = 38.dp)
        EInkButton(text = "Roots", onClick = onNavigateToRoots, minHeight = 38.dp)
        Text(
            text = state.breadcrumbs.joinToString(" / ") { it.displayName },
            color = EInkColors.Foreground,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
    EInkDivider()

    if (state.isLoading) {
        EmptyStateBox(title = "Loading folder…", subtitle = "Scanning local directory")
        return
    }
    if (state.currentEntries.isEmpty()) {
        EmptyStateBox(title = "Empty folder", subtitle = "No PDFs or subfolders found here.")
        return
    }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(state.currentEntries, key = { it.uriOrPath }) { entry ->
            when (entry) {
                is StorageEntry.Folder -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSubfolder(entry) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "[DIR] ${entry.displayName}",
                            color = EInkColors.Foreground,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Text("→", color = EInkColors.Foreground, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
                is StorageEntry.PdfFile -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenDocument(
                                    DocumentRef(
                                        id = entry.documentId,
                                        uriOrPath = entry.uriOrPath,
                                        displayName = entry.displayName,
                                        isSafUri = entry.isSafUri,
                                    ),
                                )
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.displayName,
                                color = EInkColors.Foreground,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${formatSize(entry.sizeBytes)}  •  ${formatDate(entry.lastModifiedEpochMs)}",
                                color = EInkColors.SecondaryBorder,
                                fontSize = 12.sp,
                            )
                        }
                        Text("PDF", color = EInkColors.Foreground, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            EInkDivider()
        }
    }
}

@Composable
private fun EmptyStateBox(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .border(1.5.dp, EInkColors.Foreground)
                .padding(24.dp),
        ) {
            Text(title, color = EInkColors.Foreground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(subtitle, color = EInkColors.SecondaryBorder, fontSize = 14.sp)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(16.dp))
                EInkButton(text = actionLabel, onClick = onAction, selected = true)
            }
        }
    }
}

private fun formatDate(epochMs: Long): String {
    if (epochMs <= 0L) return "-"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(epochMs))
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val mb = bytes / (1024f * 1024f)
    return if (mb >= 1f) String.format(Locale.US, "%.1f MB", mb) else "${(bytes / 1024).coerceAtLeast(1)} KB"
}
