package id.sch.man3merangin.ujian.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.sch.man3merangin.ujian.data.db.ExamPackageEntity
import id.sch.man3merangin.ujian.data.net.ExamSummary
import id.sch.man3merangin.ujian.ui.theme.Space
import id.sch.man3merangin.ujian.ui.theme.TapTarget

@Composable
fun ExamListScreen(
    studentName: String,
    exams: List<ExamPackageEntity>,
    missing: List<ExamSummary>,
    downloading: Boolean,
    error: String?,
    refreshing: Boolean,
    onOpen: (ExamPackageEntity) -> Unit,
    onRefresh: () -> Unit,
    onDownloadNow: () -> Unit,
    onLogout: () -> Unit
) {
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(Space.l),
        verticalArrangement = Arrangement.spacedBy(Space.l)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            IconBadge(Icons.Default.Person, size = 48.dp)
            Column(Modifier.weight(1f)) {
                Text("Daftar ujian", style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
                Text(studentName, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            TextButton(onClick = onLogout, modifier = Modifier.heightIn(min = TapTarget)) { Text("Keluar") }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (refreshing) "Memuat daftar ujian…" else "Daftar sudah diperbarui.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.heightIn(min = TapTarget)) {
                Text("Muat ulang")
            }
        }

        if (exams.isEmpty() && !refreshing) {
            Text(
                "Belum ada ujian",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface
            )
            Text(
                "Sambungkan internet lalu muat ulang.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )
        }

        if (error != null) Text(error, style = MaterialTheme.typography.bodyMedium, color = colors.error)

        if (missing.isNotEmpty()) {
            TextButton(onClick = onDownloadNow, enabled = !downloading, modifier = Modifier.heightIn(min = TapTarget)) {
                Text("Unduh sekarang")
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.m)) {
            items(missing, key = { "missing-${it.examId}" }) { exam ->
                Card(
                    modifier = Modifier.fillMaxWidth().heightIn(min = TapTarget),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLowest),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(Modifier.padding(Space.l), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(exam.title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                        Text(
                            if (downloading) "Mengunduh" else "Belum diunduh",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }
            items(exams, key = { it.examId }) { exam ->
                Card(
                    onClick = { onOpen(exam) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = TapTarget),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLowest),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(Modifier.padding(Space.l), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(exam.title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                        Text(
                            "${wib(exam.startAt)} – ${wib(exam.endAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Text("Siap v${exam.version}", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    }
                }
            }
        }
    }
}
