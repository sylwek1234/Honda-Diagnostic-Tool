package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.session.SessionMeta

/**
 * Saved-session history dialog: modern clean card layout with styled badges,
 * clear metadata rows and distinct action buttons (Replay, Share .hvfr, Full Log).
 */
@Composable
fun HistoryDialog(
    sessions: List<SessionMeta>,
    message: String,
    onDismiss: () -> Unit,
    onReplay: (Long) -> Unit,
    onShareSession: (Long) -> Unit,
    onShareFullLog: (Long) -> Unit,
) {
    val cardShape = RoundedCornerShape(12.dp)
    val actionShape = RoundedCornerShape(8.dp)
    val btnDark = Color(0xFF2C2C2E)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Historia sesji",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (sessions.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            "${sessions.size}",
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (message.isNotBlank()) {
                    Surface(
                        shape = actionShape,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }

                if (sessions.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Brak zapisanych sesji.\nPołącz się z motocyklem lub symulatorem — każda sesja nagrywa się automatycznie.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }

                sessions.forEach { s ->
                    ElevatedCard(
                        shape = cardShape,
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // Header: Source / Label Badge + Duration / ID
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                val isSim = s.label.contains("SYMULATOR", ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSim) Color(0xFF1E3A5F) else Color(0xFF1B4332))
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        s.label.ifBlank { "SESJA" },
                                        color = if (isSim) Color(0xFF82B1FF) else Color(0xFF69F0AE),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    "#${s.id}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            // Time line
                            Text(
                                text = "${s.started} → ${s.ended ?: "w toku"}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )

                            // Badges: Samples count, DTC count, ECM ID
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Próbki: ${s.sampleCount}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text("•", fontSize = 10.sp, color = MaterialTheme.colorScheme.outline)
                                Text(
                                    "DTC: ${s.dtcCount}",
                                    fontSize = 11.sp,
                                    color = if (s.dtcCount > 0) Color(0xFFFF9500) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (s.dtcCount > 0) FontWeight.Bold else FontWeight.Normal,
                                )
                                if (s.ecmId.isNotBlank()) {
                                    Text("•", fontSize = 10.sp, color = MaterialTheme.colorScheme.outline)
                                    Text(
                                        "ECM: ${s.ecmId}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                            }

                            Spacer(Modifier.height(2.dp))

                            // Action buttons row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Button(
                                    onClick = { onReplay(s.id) },
                                    shape = actionShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = btnDark,
                                        contentColor = Color.White,
                                    ),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1.1f).height(32.dp),
                                ) {
                                    Text("▶ Odtwórz", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }

                                OutlinedButton(
                                    onClick = { onShareSession(s.id) },
                                    shape = actionShape,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(32.dp),
                                ) {
                                    Text("Udostępnij", fontSize = 11.sp)
                                }

                                OutlinedButton(
                                    onClick = { onShareFullLog(s.id) },
                                    shape = actionShape,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(32.dp),
                                ) {
                                    Text("Log txt", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shape = actionShape) {
                Text("Zamknij", fontWeight = FontWeight.Bold)
            }
        },
    )
}
