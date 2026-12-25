package pl.hvfr.hondadtool.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n

/** Fullscreen diagnostic log viewer with upload to server, share and copy buttons. */
@Composable
fun AppLogDialog(
    logText: String,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onUploadServer: () -> Unit,
    /** null = no clear action (e.g. the combined session log viewer). */
    onClear: (() -> Unit)? = null,
    uploadStatus: String = "",
    subtitle: String = "",
    clearLabel: String = L10n.tr("Wyczyść log"),
    /** Optional extra action, e.g. sharing the raw .hvfr file of the shown session. */
    onShareSessionFile: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val btnShape = RoundedCornerShape(6.dp)
    val btnDark = Color(0xFF2C2C2E)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    tonalElevation = 2.dp,
                    shadowElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                L10n.tr("Log diagnostyczny"),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Button(
                                onClick = onUploadServer,
                                shape = btnShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF0A84FF),
                                    contentColor = Color.White,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text(L10n.tr("Wyślij na serwer"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (subtitle.isNotBlank()) {
                            Text(
                                subtitle,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(logText))
                                    Toast.makeText(ctx, L10n.tr("Skopiowano do schowka"), Toast.LENGTH_SHORT).show()
                                },
                                shape = btnShape,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp),
                            ) {
                                Text(L10n.tr("Kopiuj"), fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = onShare,
                                shape = btnShape,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp),
                            ) {
                                Text(L10n.tr("Udostępnij"), fontSize = 12.sp)
                            }
                            Button(
                                onClick = onDismiss,
                                shape = btnShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = btnDark,
                                    contentColor = Color.White,
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp),
                            ) {
                                Text(L10n.tr("Zamknij"), fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (uploadStatus.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (uploadStatus.contains("pomyślnie", ignoreCase = true)) Color(0xFF1B4332)
                                else MaterialTheme.colorScheme.errorContainer
                            )
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            uploadStatus,
                            color = if (uploadStatus.contains("pomyślnie", ignoreCase = true)) Color(0xFF69F0AE)
                            else MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp)
                        .background(Color(0xFF1C1C1E), RoundedCornerShape(8.dp))
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = logText,
                        color = Color(0xFFE5E5EA),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp,
                    )
                }

                if (onClear != null || onShareSessionFile != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onShareSessionFile != null) {
                            OutlinedButton(
                                onClick = onShareSessionFile,
                                shape = btnShape,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            ) {
                                Text(L10n.tr("Plik .hvfr"), fontSize = 12.sp)
                            }
                        }
                        if (onClear != null) {
                            TextButton(onClick = onClear) {
                                Text(clearLabel, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
