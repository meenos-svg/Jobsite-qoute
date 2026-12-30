package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.data.LaborEntryEntity
import com.example.data.ProjectPhotoEntity
import com.example.domain.JobPhotoCompressor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One person's week: every job they were on, each time they worked it (tap to fix), and the pictures they took there. */
@Composable
internal fun PersonHours(
    entries: List<LaborEntryEntity>,
    photos: List<ProjectPhotoEntity>,
    jobTitle: (Long) -> String,
    canEdit: Boolean,
    warningsFor: (LaborEntryEntity) -> List<String>,
    onEditPunch: (LaborEntryEntity) -> Unit
) {
    var zoomed by remember { mutableStateOf<ProjectPhotoEntity?>(null) }
    val now = rememberNow(entries.any { it.isRunning })
    val day = remember { SimpleDateFormat("EEE, MMM d", Locale.US) }
    val time = remember { SimpleDateFormat("h:mm a", Locale.US) }
    val jobs = (entries.map { it.estimateId } + photos.map { it.estimateId }).distinct().sortedBy { jobTitle(it).lowercase() }

    Column(Modifier.testTag("person_hours"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text("Week total", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("${formatHours(entries.sumOf { it.hours(now) })} h", style = MaterialTheme.typography.titleSmall)
        }
        if (jobs.isEmpty()) Text("No hours or pictures this week.", style = MaterialTheme.typography.bodyMedium)
        else if (canEdit && entries.isNotEmpty()) {
            Text("Tap any time to fix it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        jobs.forEach { id ->
            val punches = entries.filter { it.estimateId == id }.sortedBy { it.startedAt }
            val taken = photos.filter { it.estimateId == id }.sortedBy { it.takenAt }
            HorizontalDivider()
            Row {
                Text(jobTitle(id), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Text("${formatHours(punches.sumOf { it.hours(now) })} h", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            }
            punches.forEach { e ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .then(if (canEdit) Modifier.clickable(onClickLabel = "Fix these hours") { onEditPunch(e) } else Modifier)
                        .testTag("person_punch_${e.id}").padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            "${day.format(Date(e.startedAt))}, ${time.format(Date(e.startedAt))} to ${e.endedAt?.let { time.format(Date(it)) } ?: "now"}" +
                                if (e.breakMinutes > 0) ", ${e.breakMinutes} min lunch" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (canEdit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        if (e.note.isNotBlank()) Text(e.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        warningsFor(e).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                    Text("${formatHours(e.hours(now))} h", style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (taken.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                taken.forEach { p ->
                    AsyncImage(
                        model = remember(p.filePath, p.downloadUrl, p.thumbnailBase64) { JobPhotoCompressor.resolveImageModel(p) },
                        contentDescription = p.caption.ifBlank { "Picture from ${day.format(Date(p.takenAt))}" }, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(88.dp).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Show it bigger") { zoomed = p }.testTag("person_photo_${p.id}")
                    )
                }
            }
        }
        if (photos.isEmpty() && jobs.isNotEmpty()) {
            Text("No pictures this week. The ones taken in this app show up here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    zoomed?.let { p ->
        Dialog(onDismissRequest = { zoomed = null }) {
            Column(Modifier.clickable { zoomed = null }, horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(model = JobPhotoCompressor.resolveImageModel(p), contentDescription = p.caption, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 520.dp))
            }
        }
    }
}
