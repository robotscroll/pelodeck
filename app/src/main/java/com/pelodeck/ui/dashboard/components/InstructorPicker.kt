package com.pelodeck.ui.dashboard.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException

@Composable
private fun <T> RemoteList(
    load: suspend () -> List<T>, empty: String, error: String,
    content: @Composable (List<T>) -> Unit
) {
    var data by remember { mutableStateOf<List<T>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) {
        failed = false
        try {
            data = load()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val rows = data
    when {
        failed -> {
            Text(error)
            TextButton(onClick = { retry++ }) { Text("Try again") }
        }
        rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        rows.isEmpty() -> Text(empty)
        else -> content(rows)
    }
}

@Composable
internal fun InstructorPicker(open: (ClassTarget) -> Unit) {
    var selected by remember { mutableStateOf<Instructor?>(null) }
    RemoteList(::instructors, "No instructors yet. Try a class search above.",
        "Couldn’t load instructors. Class searches are still available.") { teachers ->
        val teacher = selected
        if (teacher == null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(teachers, key = { it.id }) { item ->
                    ElevatedCard(onClick = { selected = item }) {
                        Cover(item)
                        Text(item.name, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        } else {
            TextButton(onClick = { selected = null }) { Text("‹  All instructors") }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Cover(teacher) }
                item { Text(teacher.name, style = MaterialTheme.typography.headlineSmall) }
                item { Text(teacher.welcome) }
                item { Text("What to expect", style = MaterialTheme.typography.titleMedium) }
                item { Text(teacher.classes) }
                item {
                    Row {
                        teacher.intros.forEachIndexed { index, video ->
                            OutlinedButton(onClick = { open(video) }) { Text("▶ Intro ${index + 1}") }
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                }
                item {
                    Button(onClick = { open(ClassTarget.Uploads(teacher.id)) }) {
                        Text("All videos on YouTube")
                    }
                }
                item { Text("Latest uploads", style = MaterialTheme.typography.titleMedium) }
                item {
                    Column {
                        RemoteList({ uploads(teacher.id) }, "No recent uploads.",
                            "Feed unavailable. Open all videos above.") { videos ->
                            videos.forEach { video ->
                                TextButton(onClick = { open(video.target) }) {
                                    Text("▶  ${video.title}", Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cover(item: Instructor) {
    AsyncImage(model = item.cover, contentDescription = null,
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
}
