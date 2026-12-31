package com.playnest.player.data

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.playnest.player.ai.AiModelStatus
import com.playnest.player.ai.AiModelStore
import com.playnest.player.ai.AiTaskCancelledException
import com.playnest.player.ai.AiVideoEnhancer
import com.playnest.player.ai.CaptionLanguage
import com.playnest.player.ai.OfflineCaptioner
import com.playnest.player.ai.WhisperModelDownloader
import com.playnest.player.ai.WhisperModelPrecision
import com.playnest.player.subtitles.ParsedSubtitle
import com.playnest.player.subtitles.SubtitleParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class AiUiState(
    val models: AiModelStatus = AiModelStatus(),
    val busy: Boolean = false,
    val progress: Float = 0f,
    val stage: String? = null,
    val message: String? = null,
    val messageIsError: Boolean = false,
    val captionUri: Uri? = null,
    val captionSourceId: String? = null,
    val enhancedVideoUri: Uri? = null,
    val enhancedSourceId: String? = null,
)

data class SubtitleLoadResult(
    val subtitle: ParsedSubtitle? = null,
    val uri: Uri? = null,
    val error: String? = null,
)

class PlayNestViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = PlayNestDatabaseProvider.get(application).mediaDao()
    private val repository = MediaLibraryRepository(application, dao)
    private val modelStore = AiModelStore(application)
    private val whisperDownloader = WhisperModelDownloader(application)
    private val aiCancellation = AtomicBoolean(false)
    private val _importing = MutableStateFlow(false)
    private val _libraryMessage = MutableStateFlow<String?>(null)
    private val _aiState = MutableStateFlow(AiUiState(models = modelStore.status()))

    val aiState: StateFlow<AiUiState> = _aiState

    val items: StateFlow<List<MediaItemEntity>> = dao.observeAll().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )
    val importing: StateFlow<Boolean> = _importing
    val libraryMessage: StateFlow<String?> = _libraryMessage

    fun importFolder(uri: Uri) {
        viewModelScope.launch {
            _importing.value = true
            _libraryMessage.value = null
            try {
                val count = repository.importFolder(uri)
                _libraryMessage.value = if (count == 0) {
                    "No supported videos were found in this folder"
                } else {
                    "Library updated: $count video${if (count == 1) "" else "s"} found"
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _libraryMessage.value = error.message ?: "Unable to import this folder"
            } finally {
                _importing.value = false
            }
        }
    }

    fun importVideo(uri: Uri) {
        viewModelScope.launch {
            _importing.value = true
            _libraryMessage.value = null
            try {
                repository.importLocalVideo(uri)
                _libraryMessage.value = "Video added to your library"
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _libraryMessage.value = error.message ?: "Unable to import this video"
            } finally {
                _importing.value = false
            }
        }
    }

    fun updatePosition(item: MediaItemEntity, positionMs: Long) {
        viewModelScope.launch { repository.updatePosition(item, positionMs) }
    }

    fun markPlayed(item: MediaItemEntity) {
        viewModelScope.launch { repository.markPlayed(item) }
    }

    fun toggleFavorite(item: MediaItemEntity) {
        viewModelScope.launch { repository.toggleFavorite(item) }
    }

    fun delete(item: MediaItemEntity) {
        viewModelScope.launch { repository.delete(item) }
    }

    suspend fun loadSubtitle(item: MediaItemEntity): SubtitleLoadResult = withContext(Dispatchers.IO) {
        try {
            val uri = repository.findSubtitle(item)
                // No sidecar is a normal state, not an error shown on every video.
                ?: return@withContext SubtitleLoadResult()
            readSubtitleUri(uri)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            SubtitleLoadResult(error = error.message ?: "Unable to read the local subtitle")
        }
    }

    suspend fun loadSubtitleFile(uri: Uri): SubtitleLoadResult = withContext(Dispatchers.IO) {
        try {
            readSubtitleUri(uri)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            SubtitleLoadResult(uri = uri, error = error.message ?: "Unable to read this subtitle")
        }
    }

    private fun readSubtitleUri(uri: Uri): SubtitleLoadResult {
        val text = repository.readText(uri)
            ?: return SubtitleLoadResult(uri = uri, error = "The subtitle is missing, revoked, or too large")
        return try {
            val parsed = SubtitleParser.parseAuto(text)
            if (parsed.cues.isEmpty()) {
                SubtitleLoadResult(uri = uri, error = "No valid subtitle cues were found")
            } else {
                SubtitleLoadResult(subtitle = parsed, uri = uri)
            }
        } catch (error: Exception) {
            SubtitleLoadResult(uri = uri, error = error.message ?: "This subtitle format could not be parsed")
        }
    }

    fun refreshAiModels() {
        _aiState.value = _aiState.value.copy(models = modelStore.status())
    }

    fun importWhisperModel(uri: Uri) {
        launchAiTask("Importing Whisper model…", "Whisper model imported") {
            withContext(Dispatchers.IO) {
                modelStore.importWhisperFolder(uri) { aiCancellation.get() }
            }
        }
    }

    fun downloadWhisperModel(
        modelId: String,
        precision: WhisperModelPrecision = WhisperModelPrecision.INT8,
    ) {
        launchAiTask(
            "Preparing Whisper model download…",
            "Whisper ${precision.label} model downloaded and ready",
        ) {
            withContext(Dispatchers.IO) {
                whisperDownloader.download(
                    modelId = modelId,
                    isCancelled = { aiCancellation.get() },
                    onStage = { stage ->
                        _aiState.value = _aiState.value.copy(stage = stage)
                    },
                    onProgress = { progress ->
                        _aiState.value = _aiState.value.copy(progress = progress.coerceIn(0f, 1f))
                    },
                    precision = precision,
                )
            }
        }
    }

    fun importEnhancementModel(uri: Uri) {
        launchAiTask("Importing enhancement model…", "Enhancement model imported") {
            withContext(Dispatchers.IO) {
                modelStore.importEnhancementModel(uri) { aiCancellation.get() }
            }
        }
    }

    fun generateCaptions(item: MediaItemEntity, language: String) {
        if (_aiState.value.busy) return
        val normalizedLanguage = CaptionLanguage.normalize(language)
        if (normalizedLanguage == null) {
            _aiState.value = _aiState.value.copy(
                message = "Use a supported Whisper language code such as en, hi, mr, or ja; use blank or auto to detect",
                messageIsError = true,
            )
            return
        }
        val installedModel = modelStore.whisperModel()
        if (installedModel == null) {
            _aiState.value = _aiState.value.copy(
                message = "Import or download a Whisper model first (encoder, decoder, and tokens.txt)",
                messageIsError = true,
            )
            return
        }
        val englishOnly = CaptionLanguage.normalize(installedModel.language) == "en"
        if (englishOnly && normalizedLanguage.isNotEmpty() &&
            !CaptionLanguage.isEnglish(normalizedLanguage)
        ) {
            _aiState.value = _aiState.value.copy(
                message = "This is an English-only Whisper model; choose en or blank",
                messageIsError = true,
            )
            return
        }
        val model = when {
            englishOnly -> installedModel.copy(language = "en")
            normalizedLanguage.isEmpty() -> installedModel
            else -> installedModel.copy(language = normalizedLanguage)
        }
        _aiState.value = _aiState.value.copy(
            captionUri = null,
            captionSourceId = item.id,
        )
        val output = File(
            application.filesDir,
            "ai/captions/${UUID.randomUUID()}.srt",
        )
        launchAiTask("Generating offline captions…", "AI captions ready") {
            val result = withContext(Dispatchers.IO) {
                OfflineCaptioner(application).generate(
                    sourceUri = Uri.parse(item.uri),
                    model = model,
                    outputFile = output,
                    isCancelled = { aiCancellation.get() },
                    onStage = { stage ->
                        _aiState.value = _aiState.value.copy(stage = stage)
                    },
                    onProgress = { progress ->
                        _aiState.value = _aiState.value.copy(progress = progress.coerceIn(0f, 1f))
                    },
                    language = normalizedLanguage,
                )
            }
            _aiState.value = _aiState.value.copy(
                captionUri = Uri.fromFile(result.file),
                captionSourceId = item.id,
            )
        }
    }

    fun enhanceVideo(item: MediaItemEntity) {
        if (_aiState.value.busy) return
        val model = modelStore.enhancementModel()
        if (model == null) {
            _aiState.value = _aiState.value.copy(
                message = "Import a local super-resolution ONNX model first",
                messageIsError = true,
            )
            return
        }
        _aiState.value = _aiState.value.copy(
            enhancedVideoUri = null,
            enhancedSourceId = item.id,
        )
        val output = File(
            application.filesDir,
            "ai/enhanced/${UUID.randomUUID()}.mp4",
        )
        launchAiTask("Enhancing video offline…", "Enhanced video ready") {
            val result = withContext(Dispatchers.IO) {
                AiVideoEnhancer(application).enhance(
                    sourceUri = Uri.parse(item.uri),
                    model = model,
                    outputFile = output,
                    isCancelled = { aiCancellation.get() },
                    onStage = { stage ->
                        _aiState.value = _aiState.value.copy(stage = stage)
                    },
                    onProgress = { progress ->
                        _aiState.value = _aiState.value.copy(progress = progress.coerceIn(0f, 1f))
                    },
                )
            }
            _aiState.value = _aiState.value.copy(
                enhancedVideoUri = Uri.fromFile(result.file),
                enhancedSourceId = item.id,
            )
        }
    }

    fun cancelAiTask() {
        if (_aiState.value.busy) {
            aiCancellation.set(true)
            _aiState.value = _aiState.value.copy(stage = "Cancelling…")
        }
    }

    private fun launchAiTask(stage: String, successMessage: String, task: suspend () -> Unit) {
        if (_aiState.value.busy) return
        aiCancellation.set(false)
        // Set this before launching so two rapid button taps cannot start concurrent native tasks.
        _aiState.value = _aiState.value.copy(
            busy = true,
            progress = 0f,
            stage = stage,
            message = null,
            messageIsError = false,
        )
        viewModelScope.launch {
            try {
                task()
                _aiState.value = _aiState.value.copy(
                    busy = false,
                    progress = 1f,
                    stage = null,
                    message = successMessage,
                    messageIsError = false,
                    models = modelStore.status(),
                )
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) {
                    _aiState.value = _aiState.value.copy(busy = false, stage = null)
                    throw error
                }
                _aiState.value = _aiState.value.copy(
                    busy = false,
                    stage = null,
                    message = aiErrorMessage(error),
                    messageIsError = true,
                    models = modelStore.status(),
                )
            } catch (error: OutOfMemoryError) {
                _aiState.value = _aiState.value.copy(
                    busy = false,
                    stage = null,
                    message = "Not enough memory for this offline AI task; try a smaller model or video",
                    messageIsError = true,
                    models = modelStore.status(),
                )
            } catch (error: LinkageError) {
                _aiState.value = _aiState.value.copy(
                    busy = false,
                    stage = null,
                    message = "The offline AI native runtime could not be loaded on this device: ${error.message}",
                    messageIsError = true,
                    models = modelStore.status(),
                )
            }
        }
    }

    private fun aiErrorMessage(error: Throwable): String = when (error) {
        is AiTaskCancelledException -> "AI task cancelled"
        is java.net.UnknownHostException -> "Cannot reach the model server. Check your internet connection and try again."
        is java.net.SocketTimeoutException -> "The model download timed out. Check your connection and try again."
        is javax.net.ssl.SSLException -> "A secure connection to the model server could not be established."
        is SecurityException -> "Network access was denied. You can still import a local Whisper folder."
        is java.io.IOException -> {
            if (error.message?.contains("no space left", ignoreCase = true) == true) {
                "Not enough storage for the model download. Free space and try again."
            } else {
                error.message ?: "The offline AI task could not be completed"
            }
        }
        else -> error.message ?: "The offline AI task could not be completed"
    }

    override fun onCleared() {
        aiCancellation.set(true)
        super.onCleared()
    }
}
