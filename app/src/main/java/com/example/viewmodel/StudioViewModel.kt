package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiSceneAnalyzer
import com.example.ai.DuplicateDetector
import com.example.data.DraftRepository
import com.example.media.ExportedMp4Result
import com.example.media.Mp4VideoExporter
import com.example.media.SceneFrameRenderer
import com.example.media.VietnameseVoiceManager
import com.example.model.ActionTimelineCue
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.CropTransform
import com.example.model.GestureType
import com.example.model.MotionServiceMode
import com.example.model.ProjectDraft
import com.example.model.SampleProjectFactory
import com.example.model.SceneRenderStatus
import com.example.model.ShotType
import com.example.model.VideoScene
import com.example.model.VoicePreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "StudioViewModel"

sealed interface AiTaskStatus {
    data object Idle : AiTaskStatus
    data class Running(val message: String) : AiTaskStatus
    data class Success(val message: String) : AiTaskStatus
    data class Error(val message: String) : AiTaskStatus
}

data class StudioUiState(
    val draft: ProjectDraft,
    val selectedSceneId: String,
    val currentMobileStep: Int = 0, // 0: Tạo dự án, 1: Phân cảnh & Chỉnh cảnh, 2: Xem trước & Xuất MP4
    val showProjectDrawerOnExpanded: Boolean = false,
    val aiStatus: AiTaskStatus = AiTaskStatus.Idle,
    val isPlayingPreview: Boolean = false,
    val isPlayingAllScenes: Boolean = false,
    val previewTimeSec: Float = 0f,
    val showSafeZoneGuides: Boolean = true,
    val isExportingMp4: Boolean = false,
    val exportProgress: Float = 0f,
    val exportStatusMessage: String = "",
    val lastExportedMp4: ExportedMp4Result? = null
) {
    val selectedScene: VideoScene?
        get() = draft.scenes.firstOrNull { it.id == selectedSceneId } ?: draft.scenes.firstOrNull()
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val draftRepository = DraftRepository(application)
    private val aiSceneAnalyzer = AiSceneAnalyzer()
    val voiceManager = VietnameseVoiceManager(application)
    val frameRenderer = SceneFrameRenderer(application)
    private val mp4Exporter = Mp4VideoExporter(application, frameRenderer, voiceManager)

    private val initialDraft = run {
        val loaded = draftRepository.loadOrInitSampleDraft()
        loaded.copy(scenes = DuplicateDetector.flagDuplicates(loaded.scenes))
    }

    private val _uiState = MutableStateFlow(
        StudioUiState(
            draft = initialDraft,
            selectedSceneId = initialDraft.scenes.firstOrNull()?.id.orEmpty()
        )
    )
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var previewTickerJob: Job? = null

    init {
        // Synthesize initial sample scene audio in the background so durations & playback are ready immediately
        viewModelScope.launch {
            ensureSampleAudioSynthesized()
        }
    }

    private suspend fun ensureSampleAudioSynthesized() {
        val currentScenes = _uiState.value.draft.scenes
        val chars = _uiState.value.draft.characters
        var changed = false
        val updated = currentScenes.map { scene ->
            val existingFile = scene.generatedAudioPath?.let { File(it) }
            if (existingFile != null && existingFile.exists() && existingFile.length() > 100L) {
                scene
            } else {
                val speaker = chars.firstOrNull { it.id == scene.speakerCharacterId } ?: chars.firstOrNull()
                if (speaker != null) {
                    val res = voiceManager.synthesizeSceneDialogue(
                        sceneId = scene.id,
                        dialogueText = scene.originalDialogue,
                        voicePreset = speaker.voicePreset
                    )
                    changed = true
                    scene.copy(
                        durationSec = res.actualDurationSec,
                        generatedAudioPath = res.wavFile.absolutePath,
                        renderStatus = SceneRenderStatus.READY
                    )
                } else {
                    scene
                }
            }
        }
        if (changed) {
            updateDraft { it.copy(scenes = updated) }
        }
    }

    private fun updateDraft(transform: (ProjectDraft) -> ProjectDraft) {
        _uiState.update { state ->
            val updatedDraft = transform(state.draft).copy(
                lastSavedTimestampMillis = System.currentTimeMillis()
            )
            draftRepository.saveDraft(updatedDraft)
            val validSelectedId = if (updatedDraft.scenes.any { it.id == state.selectedSceneId }) {
                state.selectedSceneId
            } else {
                updatedDraft.scenes.firstOrNull()?.id.orEmpty()
            }
            state.copy(draft = updatedDraft, selectedSceneId = validSelectedId)
        }
    }

    fun setMobileStep(stepIndex: Int) {
        if (stepIndex != 2) {
            stopPreviewPlayback()
        }
        _uiState.update { it.copy(currentMobileStep = stepIndex.coerceIn(0, 2)) }
    }

    fun toggleExpandedProjectDrawer() {
        _uiState.update { it.copy(showProjectDrawerOnExpanded = !it.showProjectDrawerOnExpanded) }
    }

    fun updateProjectName(name: String) {
        updateDraft { it.copy(projectName = name) }
    }

    fun updateAspectRatio(aspectRatio: AspectRatioOption) {
        updateDraft { it.copy(aspectRatio = aspectRatio) }
    }

    fun updateRawScript(script: String) {
        updateDraft { it.copy(rawScript = script) }
    }

    fun updateMotionServiceMode(mode: MotionServiceMode) {
        updateDraft { it.copy(motionServiceMode = mode) }
    }

    fun toggleSubtitles(enabled: Boolean) {
        updateDraft { it.copy(subtitlesEnabled = enabled) }
    }

    fun toggleSafeZoneGuides() {
        _uiState.update { it.copy(showSafeZoneGuides = !it.showSafeZoneGuides) }
    }

    fun selectScene(sceneId: String) {
        stopPreviewPlayback()
        _uiState.update { it.copy(selectedSceneId = sceneId, previewTimeSec = 0f) }
    }

    /**
     * Imports multiple JPG, PNG, or WebP photos selected by the user via Android Photo Picker,
     * copying them into local project storage so URIs remain persistent across sessions.
     */
    fun addUploadedCharacterPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val context = getApplication<Application>()
            val photosDir = File(context.filesDir, "character_photos").apply { mkdirs() }
            val suggestedNames = listOf("Minh", "Lan", "Thầy An", "Mẹ Minh", "Hùng", "Mai", "Bác Bảo")
            val existingChars = _uiState.value.draft.characters
            val newChars = mutableListOf<CharacterProfile>()

            uris.forEachIndexed { idx, uri ->
                val charId = "char_user_${UUID.randomUUID().toString().take(6)}"
                val destFile = File(photosDir, "${charId}.jpg")
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to copy uploaded image", e)
                }

                val nameIndex = (existingChars.size + idx) % suggestedNames.size
                val voicePreset = VoicePreset.entries[(existingChars.size + idx) % VoicePreset.entries.size]
                val localUri = Uri.fromFile(destFile).toString()

                newChars.add(
                    CharacterProfile(
                        id = charId,
                        name = "${suggestedNames[nameIndex]} (${existingChars.size + idx + 1})",
                        imageUriString = localUri,
                        drawableResId = null,
                        voicePreset = voicePreset,
                        appearanceTraits = "Ảnh tham chiếu gốc: Giữ nguyên khuôn mặt, kiểu tóc và trang phục xuyên suốt các cảnh"
                    )
                )
            }

            updateDraft { draft ->
                draft.copy(characters = draft.characters + newChars)
            }
            _uiState.update {
                it.copy(aiStatus = AiTaskStatus.Success("Đã tải thêm ${newChars.size} ảnh nhân vật vào dự án."))
            }
        }
    }

    fun replaceCharacterPhoto(characterId: String, uri: Uri) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val photosDir = File(context.filesDir, "character_photos").apply { mkdirs() }
            val destFile = File(photosDir, "${characterId}_${System.currentTimeMillis()}.jpg")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                frameRenderer.clearCacheForCharacter(characterId)
                val localUri = Uri.fromFile(destFile).toString()
                updateDraft { draft ->
                    draft.copy(
                        characters = draft.characters.map { ch ->
                            if (ch.id == characterId) ch.copy(imageUriString = localUri) else ch
                        }
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to replace character photo", e)
            }
        }
    }

    fun updateCharacter(
        characterId: String,
        newName: String,
        newVoice: VoicePreset,
        newTraits: String
    ) {
        updateDraft { draft ->
            draft.copy(
                characters = draft.characters.map { ch ->
                    if (ch.id == characterId) {
                        ch.copy(name = newName, voicePreset = newVoice, appearanceTraits = newTraits)
                    } else {
                        ch
                    }
                }
            )
        }
    }

    fun removeCharacter(characterId: String) {
        val currentChars = _uiState.value.draft.characters
        if (currentChars.size <= 1) return
        updateDraft { draft ->
            val remaining = draft.characters.filterNot { it.id == characterId }
            val fallbackId = remaining.first().id
            draft.copy(
                characters = remaining,
                scenes = draft.scenes.map { sc ->
                    val app = sc.appearingCharacterIds.filterNot { it == characterId }.ifEmpty { listOf(fallbackId) }
                    val spk = if (sc.speakerCharacterId == characterId) fallbackId else sc.speakerCharacterId
                    sc.copy(appearingCharacterIds = app, speakerCharacterId = spk)
                }
            )
        }
    }

    fun resetToSampleProject() {
        stopPreviewPlayback()
        val sample = SampleProjectFactory.createSampleDraft()
        draftRepository.saveDraft(sample)
        _uiState.update {
            it.copy(
                draft = sample,
                selectedSceneId = sample.scenes.first().id,
                aiStatus = AiTaskStatus.Success("Đã tải dự án mẫu gồm 4 nhân vật (Minh, Lan, Thầy An, Mẹ Minh) và 3 cảnh hội thoại.")
            )
        }
        viewModelScope.launch {
            ensureSampleAudioSynthesized()
        }
    }

    /**
     * Uses Firebase AI Logic (gemini-4-hydrogen with ThinkingLevel.LOW + fallback to gemini-3.5-flash-lite)
     * to break down the Vietnamese script into sequential scenes while preserving 100% of user dialogue.
     */
    fun splitScriptWithAi() {
        val currentDraft = _uiState.value.draft
        if (currentDraft.rawScript.isBlank()) {
            _uiState.update {
                it.copy(aiStatus = AiTaskStatus.Error("Vui lòng nhập kịch bản trước khi phân cảnh."))
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(aiStatus = AiTaskStatus.Running("Đang phân cảnh kịch bản bằng AI (Gemini)..."))
            }
            try {
                val aiScenes = aiSceneAnalyzer.analyzeScriptToScenes(
                    rawScript = currentDraft.rawScript,
                    characters = currentDraft.characters
                )
                if (aiScenes.isEmpty()) {
                    _uiState.update {
                        it.copy(aiStatus = AiTaskStatus.Error("Không tìm thấy câu thoại nào trong kịch bản."))
                    }
                    return@launch
                }

                // Synthesize real Vietnamese voice audio for each newly split scene to get exact audio duration
                val scenesWithAudio = aiScenes.mapIndexed { idx, sc ->
                    _uiState.update {
                        it.copy(
                            aiStatus = AiTaskStatus.Running(
                                "Đang tạo giọng nói tiếng Việt & tính thời lượng thực tế cho Cảnh ${idx + 1}/${aiScenes.size}..."
                            )
                        )
                    }
                    val speaker = currentDraft.characters.firstOrNull { it.id == sc.speakerCharacterId }
                        ?: currentDraft.characters.first()
                    val synth = voiceManager.synthesizeSceneDialogue(
                        sceneId = sc.id,
                        dialogueText = sc.originalDialogue,
                        voicePreset = speaker.voicePreset
                    )
                    sc.copy(
                        durationSec = synth.actualDurationSec,
                        generatedAudioPath = synth.wavFile.absolutePath,
                        renderStatus = SceneRenderStatus.READY
                    )
                }

                val flagged = DuplicateDetector.flagDuplicates(scenesWithAudio)
                updateDraft { it.copy(scenes = flagged) }
                _uiState.update {
                    it.copy(
                        selectedSceneId = flagged.first().id,
                        currentMobileStep = 1,
                        aiStatus = AiTaskStatus.Success(
                            "Đã phân thành ${flagged.size} cảnh và đồng bộ thời lượng giọng nói tiếng Việt."
                        )
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI scene breakdown timed out", e)
                _uiState.update {
                    it.copy(aiStatus = AiTaskStatus.Error("Phân cảnh AI quá thời gian chờ. Vui lòng thử lại."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI scene breakdown failed", e)
                _uiState.update {
                    it.copy(aiStatus = AiTaskStatus.Error(e.localizedMessage ?: "Lỗi phân cảnh bằng AI."))
                }
            }
        }
    }

    fun addNewScene(copyAsDuplicateForTest: Boolean = false) {
        val currentDraft = _uiState.value.draft
        val chars = currentDraft.characters
        val firstChar = chars.firstOrNull()
        val selected = _uiState.value.selectedScene

        val newScene = if (copyAsDuplicateForTest && selected != null) {
            selected.copy(
                id = "scene_${UUID.randomUUID().toString().take(8)}",
                orderIndex = currentDraft.scenes.size,
                keepIntentionalDuplicate = false
            )
        } else {
            val defaultDialogue = "Chúng mình cùng kiểm tra lại phần trình bày trước khi bắt đầu nhé."
            VideoScene(
                id = "scene_${UUID.randomUUID().toString().take(8)}",
                orderIndex = currentDraft.scenes.size,
                appearingCharacterIds = listOfNotNull(firstChar?.id, chars.getOrNull(1)?.id),
                speakerCharacterId = null, // Mark as unclear so user can test selecting speaker
                isSpeakerUnclear = true,
                originalDialogue = defaultDialogue,
                actionSummary = "Nhân vật nói quay sang trao đổi với bạn cùng nhóm; người nghe gật đầu phản hồi.",
                actionCues = aiSceneAnalyzer.buildDefaultCuesForDialogue(
                    dialogue = defaultDialogue,
                    speakerName = firstChar?.name ?: "Nhân vật",
                    characters = chars
                ),
                durationSec = AiSceneAnalyzer.estimateSpeechDurationSec(defaultDialogue),
                shotType = ShotType.MEDIUM_TWO_SHOT,
                renderStatus = SceneRenderStatus.NOT_RENDERED
            )
        }

        val updatedScenes = DuplicateDetector.flagDuplicates(currentDraft.scenes + newScene)
        updateDraft { it.copy(scenes = updatedScenes) }
        _uiState.update { it.copy(selectedSceneId = newScene.id) }
    }

    fun deleteScene(sceneId: String) {
        val currentScenes = _uiState.value.draft.scenes
        if (currentScenes.size <= 1) return
        val remaining = currentScenes
            .filterNot { it.id == sceneId }
            .mapIndexed { idx, sc -> sc.copy(orderIndex = idx) }
        val flagged = DuplicateDetector.flagDuplicates(remaining)
        updateDraft { it.copy(scenes = flagged) }
    }

    fun moveScene(sceneId: String, direction: Int) {
        val list = _uiState.value.draft.scenes.toMutableList()
        val index = list.indexOfFirst { it.id == sceneId }
        if (index < 0) return
        val targetIndex = (index + direction).coerceIn(0, list.lastIndex)
        if (index == targetIndex) return
        val item = list.removeAt(index)
        list.add(targetIndex, item)
        val reindexed = list.mapIndexed { idx, sc -> sc.copy(orderIndex = idx) }
        val flagged = DuplicateDetector.flagDuplicates(reindexed)
        updateDraft { it.copy(scenes = flagged) }
    }

    fun assignSceneSpeaker(sceneId: String, characterId: String) {
        val chars = _uiState.value.draft.characters
        updateSceneById(sceneId) { sc ->
            val updatedAppearing = if (characterId in sc.appearingCharacterIds) {
                sc.appearingCharacterIds
            } else {
                listOf(characterId) + sc.appearingCharacterIds
            }
            val speakerName = chars.firstOrNull { it.id == characterId }?.name ?: "Nhân vật"
            sc.copy(
                speakerCharacterId = characterId,
                isSpeakerUnclear = false,
                appearingCharacterIds = updatedAppearing,
                actionCues = if (sc.actionCues.isEmpty()) {
                    aiSceneAnalyzer.buildDefaultCuesForDialogue(sc.originalDialogue, speakerName, chars)
                } else {
                    sc.actionCues
                }
            )
        }
    }

    fun toggleAppearingCharacter(sceneId: String, characterId: String) {
        updateSceneById(sceneId) { sc ->
            val current = sc.appearingCharacterIds.toMutableList()
            if (characterId in current) {
                if (current.size > 1 && characterId != sc.speakerCharacterId) {
                    current.remove(characterId)
                }
            } else {
                current.add(characterId)
            }
            sc.copy(appearingCharacterIds = current)
        }
    }

    fun updateSceneDialogueAndAction(
        sceneId: String,
        originalDialogue: String,
        actionSummary: String,
        shotType: ShotType
    ) {
        updateSceneById(sceneId) { sc ->
            sc.copy(
                originalDialogue = originalDialogue,
                actionSummary = actionSummary,
                shotType = shotType,
                durationSec = AiSceneAnalyzer.estimateSpeechDurationSec(originalDialogue)
            )
        }
    }

    fun updateSceneCrop(sceneId: String, transform: CropTransform) {
        updateSceneById(sceneId) { sc ->
            sc.copy(
                cropTransform = CropTransform(
                    panX = transform.panX.coerceIn(-0.45f, 0.45f),
                    panY = transform.panY.coerceIn(-0.45f, 0.45f),
                    zoom = transform.zoom.coerceIn(0.80f, 1.55f)
                )
            )
        }
    }

    fun resetSceneCropToSafeCenter(sceneId: String) {
        updateSceneCrop(sceneId, CropTransform(panX = 0f, panY = -0.02f, zoom = 1.0f))
    }

    fun addActionCueToScene(
        sceneId: String,
        triggerPhrase: String,
        startRatio: Float,
        description: String,
        gestureType: GestureType
    ) {
        updateSceneById(sceneId) { sc ->
            val newCue = ActionTimelineCue(
                id = "cue_${UUID.randomUUID().toString().take(6)}",
                triggerPhrase = triggerPhrase.trim(),
                startRatio = startRatio.coerceIn(0f, 0.95f),
                description = description.trim(),
                gestureType = gestureType
            )
            sc.copy(actionCues = (sc.actionCues + newCue).sortedBy { it.startRatio })
        }
    }

    fun removeActionCueFromScene(sceneId: String, cueId: String) {
        updateSceneById(sceneId) { sc ->
            sc.copy(actionCues = sc.actionCues.filterNot { it.id == cueId })
        }
    }

    fun markDuplicateAsIntentional(sceneId: String, keepIntentional: Boolean) {
        updateSceneById(sceneId) { sc ->
            sc.copy(keepIntentionalDuplicate = keepIntentional)
        }
    }

    private fun updateSceneById(sceneId: String, transform: (VideoScene) -> VideoScene) {
        updateDraft { draft ->
            val updated = draft.scenes.map { sc ->
                if (sc.id == sceneId) transform(sc) else sc
            }
            draft.copy(scenes = DuplicateDetector.flagDuplicates(updated))
        }
    }

    /**
     * Re-renders ONLY the target scene ("Tạo thử cảnh này" / "Tạo lại cảnh lỗi")
     * while strictly preserving the generated audio and state of all other scenes.
     */
    fun renderSingleScene(sceneId: String) {
        val draft = _uiState.value.draft
        val targetScene = draft.scenes.firstOrNull { it.id == sceneId } ?: return
        val speaker = draft.characters.firstOrNull { it.id == targetScene.speakerCharacterId }
            ?: draft.characters.firstOrNull()

        if (speaker == null) return

        viewModelScope.launch {
            updateSceneById(sceneId) {
                it.copy(renderStatus = SceneRenderStatus.GENERATING, renderErrorMessage = null)
            }
            try {
                val synthResult = voiceManager.synthesizeSceneDialogue(
                    sceneId = targetScene.id,
                    dialogueText = targetScene.originalDialogue,
                    voicePreset = speaker.voicePreset
                )
                updateSceneById(sceneId) { sc ->
                    sc.copy(
                        durationSec = synthResult.actualDurationSec,
                        generatedAudioPath = synthResult.wavFile.absolutePath,
                        renderStatus = SceneRenderStatus.READY,
                        renderErrorMessage = null,
                        renderRevision = sc.renderRevision + 1
                    )
                }
                // Immediately preview the newly rendered scene
                selectScene(sceneId)
                startPreviewPlayback(playAll = false)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to render scene $sceneId", e)
                updateSceneById(sceneId) { sc ->
                    sc.copy(
                        renderStatus = SceneRenderStatus.FAILED,
                        renderErrorMessage = e.localizedMessage ?: "Lỗi đồng bộ âm thanh"
                    )
                }
            }
        }
    }

    /**
     * Renders and synchronizes all scenes sequentially ("Tạo toàn bộ video").
     */
    fun renderAllScenes() {
        val draft = _uiState.value.draft
        val scenes = draft.scenes
        val chars = draft.characters
        if (scenes.isEmpty() || chars.isEmpty()) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(aiStatus = AiTaskStatus.Running("Đang tạo và đồng bộ khẩu hình cho toàn bộ ${scenes.size} cảnh..."))
            }
            for ((index, scene) in scenes.withIndex()) {
                updateSceneById(scene.id) {
                    it.copy(renderStatus = SceneRenderStatus.GENERATING, renderErrorMessage = null)
                }
                try {
                    val speaker = chars.firstOrNull { it.id == scene.speakerCharacterId } ?: chars.first()
                    val synth = voiceManager.synthesizeSceneDialogue(
                        sceneId = scene.id,
                        dialogueText = scene.originalDialogue,
                        voicePreset = speaker.voicePreset
                    )
                    updateSceneById(scene.id) { sc ->
                        sc.copy(
                            durationSec = synth.actualDurationSec,
                            generatedAudioPath = synth.wavFile.absolutePath,
                            renderStatus = SceneRenderStatus.READY,
                            renderErrorMessage = null,
                            renderRevision = sc.renderRevision + 1
                        )
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Scene ${index + 1} failed during full render", e)
                    updateSceneById(scene.id) { sc ->
                        sc.copy(
                            renderStatus = SceneRenderStatus.FAILED,
                            renderErrorMessage = e.localizedMessage ?: "Lỗi tạo cảnh"
                        )
                    }
                }
            }
            _uiState.update {
                it.copy(
                    aiStatus = AiTaskStatus.Success("Đã đồng bộ xong toàn bộ ${scenes.size} cảnh! Đang phát xem trước.")
                )
            }
            startPreviewPlayback(playAll = true)
        }
    }

    fun startPreviewPlayback(playAll: Boolean) {
        stopPreviewPlayback()
        val draft = _uiState.value.draft
        val startScene = if (playAll) {
            draft.scenes.firstOrNull()
        } else {
            _uiState.value.selectedScene
        } ?: return

        _uiState.update {
            it.copy(
                selectedSceneId = startScene.id,
                isPlayingPreview = true,
                isPlayingAllScenes = playAll,
                previewTimeSec = 0f
            )
        }

        val speaker = draft.characters.firstOrNull { it.id == startScene.speakerCharacterId }
            ?: draft.characters.firstOrNull()
        if (speaker != null) {
            voiceManager.playSceneAudio(
                wavPath = startScene.generatedAudioPath,
                dialogueText = startScene.originalDialogue,
                voicePreset = speaker.voicePreset
            )
        }

        previewTickerJob = viewModelScope.launch {
            val stepMs = 40L
            while (isActive && _uiState.value.isPlayingPreview) {
                delay(stepMs)
                val state = _uiState.value
                val currentScene = state.selectedScene ?: break
                val nextTime = state.previewTimeSec + (stepMs / 1000f)

                if (nextTime < currentScene.durationSec) {
                    _uiState.update { it.copy(previewTimeSec = nextTime) }
                } else if (state.isPlayingAllScenes) {
                    val scenes = state.draft.scenes
                    val currentIdx = scenes.indexOfFirst { it.id == currentScene.id }
                    if (currentIdx in 0 until scenes.lastIndex) {
                        val nextScene = scenes[currentIdx + 1]
                        _uiState.update {
                            it.copy(selectedSceneId = nextScene.id, previewTimeSec = 0f)
                        }
                        val nextSpeaker = state.draft.characters.firstOrNull { it.id == nextScene.speakerCharacterId }
                            ?: state.draft.characters.firstOrNull()
                        if (nextSpeaker != null) {
                            voiceManager.playSceneAudio(
                                wavPath = nextScene.generatedAudioPath,
                                dialogueText = nextScene.originalDialogue,
                                voicePreset = nextSpeaker.voicePreset
                            )
                        }
                    } else {
                        stopPreviewPlayback()
                        break
                    }
                } else {
                    stopPreviewPlayback()
                    break
                }
            }
        }
    }

    fun stopPreviewPlayback() {
        previewTickerJob?.cancel()
        previewTickerJob = null
        voiceManager.stopAudioPlayback()
        _uiState.update {
            it.copy(isPlayingPreview = false, isPlayingAllScenes = false)
        }
    }

    fun seekPreview(timeSec: Float) {
        val maxDur = _uiState.value.selectedScene?.durationSec ?: 5f
        _uiState.update { it.copy(previewTimeSec = timeSec.coerceIn(0f, maxDur)) }
    }

    /**
     * Exports all scenes into a real H.264 + AAC .mp4 video file with Vietnamese audio
     * and optional Vietnamese subtitles.
     */
    fun exportToMp4() {
        val state = _uiState.value
        if (state.isExportingMp4) return
        stopPreviewPlayback()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExportingMp4 = true,
                    exportProgress = 0.02f,
                    exportStatusMessage = "Đang khởi tạo bộ mã hóa H.264 / AAC MP4..."
                )
            }
            try {
                val result = mp4Exporter.exportProjectToMp4(
                    projectName = state.draft.projectName,
                    aspectRatio = state.draft.aspectRatio,
                    characters = state.draft.characters,
                    scenes = state.draft.scenes,
                    subtitlesEnabled = state.draft.subtitlesEnabled,
                    onProgress = { progress, message ->
                        _uiState.update {
                            it.copy(exportProgress = progress, exportStatusMessage = message)
                        }
                    }
                )
                _uiState.update {
                    it.copy(
                        isExportingMp4 = false,
                        exportProgress = 1f,
                        exportStatusMessage = "Xuất MP4 thành công: ${result.mp4File.name}",
                        lastExportedMp4 = result
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "MP4 export failed", e)
                _uiState.update {
                    it.copy(
                        isExportingMp4 = false,
                        exportStatusMessage = "Lỗi xuất MP4: ${e.localizedMessage ?: "Không xác định"}"
                    )
                }
            }
        }
    }

    fun saveExportedMp4ToUserUri(targetUri: Uri) {
        val exported = _uiState.value.lastExportedMp4 ?: return
        viewModelScope.launch {
            val ok = mp4Exporter.copyExportedMp4ToUri(exported.mp4File, targetUri)
            _uiState.update {
                it.copy(
                    exportStatusMessage = if (ok) {
                        "Đã lưu file MP4 vào thư mục bạn chọn!"
                    } else {
                        "Không thể ghi file MP4 vào đường dẫn đã chọn."
                    }
                )
            }
        }
    }

    fun buildShareMp4Intent(): Intent? {
        val exported = _uiState.value.lastExportedMp4 ?: return null
        val context = getApplication<Application>()
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                exported.mp4File
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create share intent for MP4", e)
            null
        }
    }

    fun dismissAiBanner() {
        _uiState.update { it.copy(aiStatus = AiTaskStatus.Idle) }
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.shutdown()
    }
}
