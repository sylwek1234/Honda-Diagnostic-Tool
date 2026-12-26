package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.SessionMeta

/**
 * Full-screen, clean and straightforward session history view.
 * No heavy card backgrounds or nested borders — simple separated rows,
 * high contrast, with clear Odtwórz / Udostępnij / Log txt buttons and a
 * delete action guarded by a confirmation dialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryDialog(
    sessions: List<SessionMeta>,
    message: String,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
    onReplay: (Long) -> Unit,
    onSummary: (Long) -> Unit,
    /** Shares the raw .hvfr session file (import/replay on any device). */
    onShareSession: (Long) -> Unit,
    /** Opens the combined session log viewer (with upload to the server). */
    onOpenSessionLog: (Long) -> Unit,
    /** Ids locked against deletion (prefs-backed). */
    lockedSessions: Set<Long>,
    /** Saves a custom label and/or the delete lock for the session. */
    onRenameSession: (Long, String, Boolean) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val btnShape = RoundedCornerShape(6.dp)
    val btnDark = Color(0xFF2C2C2E)
    var pendingDelete by remember { mutableStateOf<SessionMeta?>(null) }
    var pendingRename by remember { mutableStateOf<SessionMeta?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top header bar
                Surface(
                    tonalElevation = 2.dp,
                    shadowElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                L10n.tr("Historia sesji"),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (sessions.isNotEmpty()) {
                                Text(
                                    "(${sessions.size})",
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(
                                onClick = onImport,
                                shape = btnShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text(L10n.tr("Importuj"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = onDismiss,
                                shape = btnShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = btnDark,
                                    contentColor = Color.White,
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text(L10n.tr("Zamknij"), fontSize = 13.sp)
                            }
                        }
                    }
                }

                if (message.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 13.sp,
                        )
                    }
                }

                if (sessions.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            L10n.tr("Brak zapisanych sesji.\nSesje zapisują się automatycznie po połączeniu z motocyklem lub symulatorem."),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(32.dp),
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        itemsIndexed(sessions, key = { _, s -> s.id }) { index, s ->
                            if (index > 0) {
                                HorizontalDivider(
                                    thickness = 2.dp,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                            SessionRow(
                                s = s,
                                locked = lockedSessions.contains(s.id),
                                btnDark = btnDark,
                                btnShape = btnShape,
                                onReplay = { onReplay(s.id) },
                                onSummary = { onSummary(s.id) },
                                onShareSession = { onShareSession(s.id) },
                                onOpenSessionLog = { onOpenSessionLog(s.id) },
                                onRenameClick = { pendingRename = s },
                                onDelete = { pendingDelete = s },
                            )
                        }
                    }
                }
            }
        }
    }

    // Custom label + delete lock (tap on the session label or the lock badge)
    pendingRename?.let { s ->
        val initialLocked = lockedSessions.contains(s.id)
        var name by remember { mutableStateOf(if (s.label == "USB" || s.label == "Sesja") "" else s.label) }
        var locked by remember { mutableStateOf(initialLocked) }
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text(L10n.tr("Nazwa sesji")) },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        label = { Text(L10n.tr("Nazwa własna")) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = locked, onCheckedChange = { locked = it })
                        Text(L10n.tr("Zablokuj przed usunięciem"), fontSize = 14.sp)
                    }
                    if (initialLocked) {
                        Text(
                            L10n.tr("Sesja zablokowana przed usunięciem."),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameSession(s.id, name.trim(), locked)
                    pendingRename = null
                }) { Text(L10n.tr("Zapisz")) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRename = null }) { Text(L10n.tr("Anuluj")) }
            },
        )
    }

    // Confirmation before an irreversible delete (.hvfr + text log)
    pendingDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(L10n.tr("Usunąć sesję?")) },
            text = {
                Text(
                    L10n.histDeleteConfirm(s.id, s.started, s.sampleCount),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDelete = null
                        onDelete(s.id)
                    },
                    shape = btnShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF453A),
                        contentColor = Color.White,
                    ),
                ) {
                    Text(L10n.tr("Usuń"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }, shape = btnShape) { Text(L10n.tr("Anuluj")) }
            },
        )
    }
}

@Composable
private fun SessionRow(
    s: SessionMeta,
    locked: Boolean,
    btnDark: Color,
    btnShape: RoundedCornerShape,
    onReplay: () -> Unit,
    onSummary: () -> Unit,
    onShareSession: () -> Unit,
    onOpenSessionLog: () -> Unit,
    onRenameClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Line 1: Label (tap = rename / lock) + Time span
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.clickable { onRenameClick() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    s.label.ifBlank { L10n.tr("Sesja") },
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = if (s.label.contains("SYMULATOR", ignoreCase = true)) Color(0xFF0A84FF)
                    else Color(0xFF30D158),
                )
                if (locked) {
                    Text("  🔒", fontSize = 12.sp, color = Color(0xFFFFD60A))
                }
            }
            Text(
                "${s.started} → ${s.ended ?: L10n.tr("w toku")}",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        // Line 2: Stats (próbki, DTC)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                L10n.histSamples(s.sampleCount),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("•", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
            Text(
                L10n.histDtc(s.dtcCount),
                fontSize = 12.sp,
                color = if (s.dtcCount > 0) Color(0xFFFF453A) else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (s.dtcCount > 0) FontWeight.Bold else FontWeight.Normal,
            )
        }

        // Line 3: Primary actions (replay / summary / comm log / delete)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(
                onClick = onReplay,
                shape = btnShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = btnDark,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.weight(1.3f).height(34.dp),
            ) {
                Text(L10n.tr("▶ Odtwórz"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }

            // Ride statistics computed from this session's samples
            OutlinedButton(
                onClick = onSummary,
                shape = btnShape,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                modifier = Modifier.weight(1.7f).height(34.dp),
            ) {
                Text(L10n.tr("Podsumowanie"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }

            OutlinedButton(
                onClick = if (locked) onRenameClick else onDelete,
                shape = btnShape,
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (locked) Color(0xFFFFD60A) else Color(0xFFFF453A),
                ),
                modifier = Modifier.width(42.dp).height(34.dp),
            ) {
                Text(if (locked) "🔒" else "🗑", fontSize = 14.sp)
            }
        }

        // Line 4: session file (.hvfr) share + the combined session log viewer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = onShareSession,
                shape = btnShape,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(34.dp),
            ) {
                Text(L10n.tr("Udostępnij"), fontSize = 12.sp, maxLines = 1)
            }

            OutlinedButton(
                onClick = onOpenSessionLog,
                shape = btnShape,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(34.dp),
            ) {
                Text(L10n.tr("Log sesji"), fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
