package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.data.ProjectPhotoEntity
import com.example.domain.JobPhotoCompressor
import com.example.domain.RoomPhotos
import com.example.domain.WalkSheet
import java.io.File
import java.util.UUID

/** The quote's pictures, which room each is in, and what can be done with them. */
class WalkPhotos(
    val all: List<ProjectPhotoEntity> = emptyList(),
    val tags: Map<Long, RoomPhotos.Tag> = emptyMap(),
    /** Room, pictures, the camera's temp file, and a callback with how many couldn't be read. */
    val add: (WalkSheet.Room, List<Uri>, File?, (Int) -> Unit) -> Unit = { _, _, _, _ -> },
    val file: (List<ProjectPhotoEntity>, WalkSheet.Room?) -> Unit = { _, _ -> },
    val note: (ProjectPhotoEntity, String) -> Unit = { _, _ -> }
) {
    fun inRoom(r: WalkSheet.Room): List<ProjectPhotoEntity> = if (r.id.isBlank()) emptyList() else all.filter { tags[it.id]?.roomId == r.id }

    /** Pictures of the job that aren't in any room still on the sheet. Ones pinned to a quote line are left alone. */
    fun loose(sheet: WalkSheet): List<ProjectPhotoEntity> {
        val ids = sheet.rooms.map { it.id }.toSet()
        return all.filter { !it.isLineItemAttachment && tags[it.id]?.roomId !in ids }
    }
}

/** Opens the camera or the phone's photo picker for a room, and tracks what's saving. */
internal class RoomCamera(val take: (WalkSheet.Room) -> Unit, val pick: (WalkSheet.Room) -> Unit, val status: Map<String, String>)

@Composable
internal fun rememberRoomCamera(photos: WalkPhotos, sheet: () -> WalkSheet): RoomCamera {
    val context = LocalContext.current
    val now by rememberUpdatedState(photos)
    val status = remember { mutableStateMapOf<String, String>() }
    // Survive the phone closing the app while the camera is open
    var roomId by rememberSaveable { mutableStateOf("") }
    var shotPath by rememberSaveable { mutableStateOf("") }

    fun uriOf(f: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
    fun save(uris: List<Uri>, file: File?) {
        val room = sheet().rooms.firstOrNull { it.id == roomId }
        if (room == null) { file?.delete(); return }
        status[room.id] = if (uris.size == 1) "Saving the picture..." else "Saving ${uris.size} pictures..."
        now.add(room, uris, file) { failed ->
            if (failed == 0) status.remove(room.id)
            else status[room.id] = if (uris.size == 1) "That picture didn't save. Try it again." else "$failed of ${uris.size} pictures didn't save. Try those again."
        }
    }
    val shoot = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = File(shotPath)
        if (ok && shotPath.isNotBlank()) save(listOf(uriOf(file)), file) else file.delete()
        shotPath = ""
    }
    fun open() {
        runCatching {
            val file = File(File(context.cacheDir, "camera_captures").apply { mkdirs() }, "room_${UUID.randomUUID()}.jpg")
            shotPath = file.path
            shoot.launch(uriOf(file))
        }.onFailure { status[roomId] = "The camera won't open right now." }
    }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        if (yes) open() else status[roomId] = "The app needs camera permission to take pictures."
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris -> if (uris.isNotEmpty()) save(uris, null) }
    return RoomCamera(
        take = { r ->
            roomId = r.id; status.remove(r.id)
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) open()
            else allow.launch(Manifest.permission.CAMERA)
        },
        pick = { r ->
            roomId = r.id; status.remove(r.id)
            runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                .onFailure { status[r.id] = "The photo picker won't open right now." }
        },
        status = status
    )
}

/** A room's pictures: take one, pick some, or sort in ones already on the quote. Tap a picture to write on it. */
@Composable
internal fun RoomPictures(room: WalkSheet.Room, sheet: WalkSheet, photos: WalkPhotos, camera: RoomCamera) {
    var openId by remember { mutableStateOf<Long?>(null) }
    var sorting by remember { mutableStateOf(false) }
    val mine = photos.inRoom(room)
    val loose = photos.loose(sheet)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ camera.take(room) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("walk_take_photo")) { Text("Take a picture") }
            OutlinedButton({ camera.pick(room) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("walk_pick_photo")) { Text("From my phone") }
        }
        if (loose.isNotEmpty()) TextButton({ sorting = true }, Modifier.heightIn(min = 48.dp).testTag("walk_sort_photos")) {
            Text(if (loose.size == 1) "1 picture on this quote has no room" else "${loose.size} pictures on this quote have no room")
        }
        camera.status[room.id]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (mine.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(mine, key = { it.id }) { p ->
                val note = RoomPhotos.note(p.caption, photos.tags[p.id]?.label)
                Column(Modifier.width(112.dp).clickable { openId = p.id }.testTag("walk_photo_${p.id}")) {
                    Picture(p, note.ifBlank { "Picture of ${room.name}" }, Modifier.size(112.dp))
                    Text(note.ifBlank { "Add a note" }, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (note.isBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }

    mine.firstOrNull { it.id == openId }?.let { p ->
        val before = RoomPhotos.note(p.caption, photos.tags[p.id]?.label)
        var text by remember(p.id) { mutableStateOf(before) }
        fun close() { if (text.trim() != before) photos.note(p, text); openId = null }
        AlertDialog(
            onDismissRequest = ::close,
            title = { Text(room.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Picture(p, "Picture of ${room.name}", Modifier.fillMaxWidth().heightIn(max = 320.dp), ContentScale.Fit)
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().testTag("walk_photo_note"), label = { Text("What's in this picture") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                }
            },
            confirmButton = { TextButton(::close) { Text("Done") } },
            dismissButton = { TextButton({ photos.file(listOf(p.copy(caption = RoomPhotos.caption(photos.tags[p.id]?.label.orEmpty(), text))), null); openId = null }) { Text("Wrong room") } }
        )
    }

    if (sorting) {
        var picked by remember { mutableStateOf(emptySet<Long>()) }
        AlertDialog(
            onDismissRequest = { sorting = false },
            title = { Text("Which ones are ${room.name}?") },
            text = {
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.heightIn(max = 440.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(loose, key = { it.id }) { p ->
                        val on = p.id in picked
                        Surface(onClick = { picked = if (on) picked - p.id else picked + p.id }, shape = MaterialTheme.shapes.small,
                            border = if (on) BorderStroke(4.dp, MaterialTheme.colorScheme.primary) else null, modifier = Modifier.testTag("walk_loose_${p.id}")) {
                            Picture(p, p.caption.ifBlank { "Picture with no room" } + if (on) ", picked" else "", Modifier.aspectRatio(1f))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({ photos.file(loose.filter { it.id in picked }, room); sorting = false }, enabled = picked.isNotEmpty(), modifier = Modifier.testTag("walk_sort_done")) {
                    Text(if (picked.isEmpty()) "Pick some" else "Put ${picked.size} in ${room.name}")
                }
            },
            dismissButton = { TextButton({ sorting = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Picture(p: ProjectPhotoEntity, says: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val model = remember(p.filePath, p.downloadUrl, p.thumbnailBase64) { JobPhotoCompressor.resolveImageModel(p) }
    AsyncImage(model, contentDescription = says, contentScale = scale, modifier = modifier)
}
