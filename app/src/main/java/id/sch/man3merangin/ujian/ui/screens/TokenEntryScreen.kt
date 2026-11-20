package id.sch.man3merangin.ujian.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import id.sch.man3merangin.ujian.time.WindowState
import id.sch.man3merangin.ujian.ui.theme.MonoStyle
import id.sch.man3merangin.ujian.ui.theme.Space
import id.sch.man3merangin.ujian.ui.theme.TapTarget

internal fun windowMessage(window: WindowState): String? = when (window) {
    WindowState.OPEN -> null
    WindowState.BEFORE -> "Ujian belum dimulai"
    WindowState.ENDED -> "Ujian sudah berakhir"
    WindowState.NOT_SYNCED -> "Jam belum tersinkron, sambungkan internet sekali"
}

@Composable
fun TokenEntryScreen(
    examTitle: String,
    window: WindowState,
    isLoading: Boolean,
    errorMessage: String?,
    onSubmit: (token: String) -> Unit,
    onBack: () -> Unit
) {
    // Token is case-sensitive and chosen by the teacher: no uppercasing, no length cap, no character filter.
    var token by remember { mutableStateOf("") }
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val blocked = windowMessage(window)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.l, vertical = Space.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconBadge(Icons.Default.School, size = 72.dp)
        Spacer(Modifier.size(Space.m))
        Text(
            examTitle,
            style = MaterialTheme.typography.titleLarge,
            color = colors.onBackground,
            textAlign = TextAlign.Center
        )
        Text(
            "Masukkan token dari pengawas.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.size(Space.xl))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLowest),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier.padding(Space.l),
                verticalArrangement = Arrangement.spacedBy(Space.l)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        modifier = Modifier.fillMaxWidth().testTag("token"),
                        label = { Text("Token ujian") },
                        leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                        textStyle = MonoStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii
                        ),
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                        supportingText = { Text("Token ada pada pengawas ruang.") }
                    )
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                            if (!clip.isNullOrBlank()) token = clip.trim()
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .heightIn(min = TapTarget)
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Space.xs))
                        Text("Tempel token")
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceContainer, MaterialTheme.shapes.small)
                        .padding(Space.m),
                    horizontalArrangement = Arrangement.spacedBy(Space.m),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = colors.primary)
                    Text(
                        "Selama ujian, tangkapan layar dinonaktifkan. Keluar dari aplikasi akan dicatat dan dilaporkan ke guru.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }

                val message = blocked ?: errorMessage
                if (!message.isNullOrBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        textAlign = TextAlign.Center
                    )
                }

                Button(
                    onClick = { onSubmit(token.trim()) },
                    enabled = blocked == null && !isLoading && token.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = TapTarget)
                        .testTag("tokenSubmit"),
                    shape = MaterialTheme.shapes.small
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = colors.onPrimary,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(Space.s))
                        Text("Memeriksa token…")
                    } else {
                        Text("Masuk ujian")
                        Spacer(Modifier.width(Space.s))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }

                TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = TapTarget)) {
                    Text("Kembali ke daftar ujian")
                }
            }
        }
    }
}
