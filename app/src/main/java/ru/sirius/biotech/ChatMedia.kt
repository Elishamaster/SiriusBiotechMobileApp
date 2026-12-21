package ru.sirius.biotech

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

private const val CHAT_MEDIA_LIMIT = 20L * 1024 * 1024

internal enum class ChatMediaKind(val label: String, val mimeTypes: List<String>) {
    Photo("Фото", listOf("image/jpeg", "image/png", "image/webp")),
    Video("Видео", listOf("video/mp4", "video/webm")),
    Audio("Аудио", listOf("audio/mpeg", "audio/mp4", "audio/aac", "audio/ogg", "audio/wav", "audio/webm"));

    companion object {
        fun fromMimeType(mimeType: String?) = entries.firstOrNull { mimeType in it.mimeTypes }
        val acceptedMimeTypes = entries.flatMap { it.mimeTypes }.toTypedArray()
    }
}

internal data class ChatUpload(val file: File, val mimeType: String)
internal class ChatMediaException(message: String) : IOException(message)

internal suspend fun InputStream.copyChatMediaTo(output: OutputStream) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = read(buffer)
        if (count < 0) break
        total += count
        if (total > CHAT_MEDIA_LIMIT) throw ChatMediaException("Размер файла превышает 20 МБ.")
        output.write(buffer, 0, count)
    }
    if (total == 0L) throw ChatMediaException("Файл пуст.")
}

internal suspend fun prepareChatUpload(context: Context, uri: Uri): ChatUpload {
    val file = File(context.cacheDir, "chat-upload-${UUID.randomUUID()}")
    try {
        return withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri)?.lowercase()
            if (mimeType == null || ChatMediaKind.fromMimeType(mimeType) == null) {
                throw ChatMediaException("Этот формат файла не поддерживается.")
            }
            val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open attachment")
            input.use { file.outputStream().use { output -> input.copyChatMediaTo(output) } }
            ChatUpload(file, mimeType)
        }
    } catch (error: Exception) {
        file.delete()
        throw error
    }
}

@Composable
internal fun ChatMediaIcon(kind: ChatMediaKind, tint: Color) {
    val icon = when (kind) {
        ChatMediaKind.Photo -> Icons.Default.Image
        ChatMediaKind.Video -> Icons.Default.VideoFile
        ChatMediaKind.Audio -> Icons.Default.AudioFile
    }
    Icon(icon, contentDescription = null, tint = tint)
}

@Composable
internal fun ChatMediaDialog(
    message: ChatMessage,
    kind: ChatMediaKind,
    repository: ChatRepository,
    onClose: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val context = LocalContext.current
    val file = remember(message.id) { File(context.cacheDir, "chat-view-${UUID.randomUUID()}") }
    var loaded by remember(file) { mutableStateOf(false) }
    var image by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    var loadError by remember(file) { mutableStateOf<String?>(null) }
    var playbackError by remember(file) { mutableStateOf(false) }
    var attempt by remember(file) { mutableIntStateOf(0) }
    DisposableEffect(file) { onDispose { file.delete() } }
    LaunchedEffect(file, attempt) {
        try {
            repository.downloadMedia(message.id, checkNotNull(message.mediaType), file)
            if (kind == ChatMediaKind.Photo) image = withContext(Dispatchers.IO) { decodeChatImage(file) }
            loaded = true
        } catch (error: CancellationException) {
            file.delete()
            throw error
        } catch (error: Exception) {
            if ((error as? ApiException)?.status == 401) onSessionExpired()
            else loadError = "Не удалось открыть вложение."
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Canvas).safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(kind.label, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Ink)
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Закрыть вложение", tint = Ink) }
            }
            Box(Modifier.fillMaxWidth().weight(1f).padding(12.dp), contentAlignment = Alignment.Center) {
                when {
                    loadError != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(loadError.orEmpty(), color = Ink)
                        TextButton(onClick = { loadError = null; attempt++ }) { Text("Повторить") }
                    }
                    playbackError -> Text("Устройство не может воспроизвести этот файл.", color = Ink)
                    !loaded -> CircularProgressIndicator(color = Teal)
                    kind == ChatMediaKind.Photo -> image?.let {
                        Image(it, "Вложенное фото", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                    kind == ChatMediaKind.Video -> ChatVideo(file) { playbackError = true }
                    kind == ChatMediaKind.Audio -> ChatAudio(file) { playbackError = true }
                }
            }
        }
    }
}

private fun decodeChatImage(file: File): ImageBitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2
    return BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
        ?: throw IOException("Cannot decode attachment")
}

@Composable
private fun ChatVideo(file: File, onError: () -> Unit) {
    var video by remember(file) { mutableStateOf<VideoView?>(null) }
    PausePlaybackOnBackground { video?.pause() }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            VideoView(context).apply {
                video = this
                val controls = MediaController(context)
                setMediaController(controls)
                setOnPreparedListener { controls.show() }
                setOnErrorListener { _, _, _ -> onError(); true }
                setVideoPath(file.absolutePath)
            }
        },
        onReset = null,
        onRelease = { it.stopPlayback(); video = null },
    )
}

@Composable
private fun ChatAudio(file: File, onError: () -> Unit) {
    var player by remember(file) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(file) { mutableStateOf(false) }
    DisposableEffect(file) {
        val audio = MediaPlayer()
        audio.setOnPreparedListener { player = it }
        audio.setOnCompletionListener { playing = false }
        audio.setOnErrorListener { _, _, _ -> onError(); true }
        try {
            audio.setDataSource(file.absolutePath)
            audio.prepareAsync()
        } catch (_: Exception) {
            onError()
        }
        onDispose { audio.release() }
    }
    PausePlaybackOnBackground {
        if (playing) {
            player?.pause()
            playing = false
        }
    }
    if (player == null) CircularProgressIndicator(color = Teal)
    else Button(onClick = {
        val audio = player ?: return@Button
        if (playing) audio.pause() else audio.start()
        playing = !playing
    }) {
        Text(if (playing) "Пауза" else "Воспроизвести")
    }
}

@Composable
private fun PausePlaybackOnBackground(onPause: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pause by rememberUpdatedState(onPause)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}
