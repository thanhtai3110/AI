package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.VideoSettings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AspectRatioOption
import com.example.ui.components.ProjectSetupStep
import com.example.ui.components.SceneInspectorPanel
import com.example.ui.components.SceneListPanel
import com.example.ui.components.VideoPreviewCanvas
import com.example.ui.theme.EmeraldSuccess
import com.example.viewmodel.AiTaskStatus
import com.example.viewmodel.StudioUiState
import com.example.viewmodel.StudioViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    viewModel: StudioViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // Handle back press on mobile when in Step 2 or Step 3
    BackHandler(enabled = state.currentMobileStep > 0) {
        viewModel.setMobileStep(state.currentMobileStep - 1)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isDesktopOrTablet = maxWidth >= 840.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                StudioTopBar(
                    state = state,
                    isDesktopOrTablet = isDesktopOrTablet,
                    onSelectAspectRatio = viewModel::updateAspectRatio,
                    onToggleProjectDrawer = viewModel::toggleExpandedProjectDrawer,
                    onSplitWithAi = viewModel::splitScriptWithAi
                )
            },
            bottomBar = {
                if (!isDesktopOrTablet) {
                    MobileStepNavigationBar(
                        currentStep = state.currentMobileStep,
                        sceneCount = state.draft.scenes.size,
                        onSelectStep = viewModel::setMobileStep
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // AI Status Banner (Running / Success / Error)
                AiStatusBanner(
                    status = state.aiStatus,
                    onDismiss = viewModel::dismissAiBanner
                )

                if (isDesktopOrTablet) {
                    // Desktop / Expanded 3-Column Layout:
                    // Left: Scene List | Center: Video Preview & Export | Right: Scene Inspector
                    AnimatedVisibility(visible = state.showProjectDrawerOnExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {
                            ProjectSetupStep(
                                draft = state.draft,
                                onUpdateProjectName = viewModel::updateProjectName,
                                onSelectAspectRatio = viewModel::updateAspectRatio,
                                onSelectMotionMode = viewModel::updateMotionServiceMode,
                                onAddCharacterPhotos = viewModel::addUploadedCharacterPhotos,
                                onReplaceCharacterPhoto = viewModel::replaceCharacterPhoto,
                                onUpdateCharacter = viewModel::updateCharacter,
                                onRemoveCharacter = viewModel::removeCharacter,
                                onUpdateRawScript = viewModel::updateRawScript,
                                onSplitScriptWithAi = viewModel::splitScriptWithAi,
                                onResetSampleProject = viewModel::resetToSampleProject
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                    ) {
                        // Left Column: Scene List
                        Column(
                            modifier = Modifier
                                .weight(1.05f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                        ) {
                            SceneListPanel(
                                scenes = state.draft.scenes,
                                characters = state.draft.characters,
                                aspectRatio = state.draft.aspectRatio,
                                selectedSceneId = state.selectedSceneId,
                                onSelectScene = viewModel::selectScene,
                                onAddScene = viewModel::addNewScene,
                                onDeleteScene = viewModel::deleteScene,
                                onMoveSceneUp = { id -> viewModel.moveScene(id, -1) },
                                onMoveSceneDown = { id -> viewModel.moveScene(id, 1) },
                                onAssignSpeaker = viewModel::assignSceneSpeaker,
                                onMarkIntentionalDuplicate = viewModel::markDuplicateAsIntentional,
                                onRenderSingleScene = viewModel::renderSingleScene
                            )
                        }

                        // Center Column: Video Preview & MP4 Export
                        Column(
                            modifier = Modifier
                                .weight(1.25f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                        ) {
                            val selectedScene = state.selectedScene
                            VideoPreviewCanvas(
                                scene = selectedScene,
                                allScenes = state.draft.scenes,
                                characters = state.draft.characters,
                                aspectRatio = state.draft.aspectRatio,
                                motionServiceMode = state.draft.motionServiceMode,
                                subtitlesEnabled = state.draft.subtitlesEnabled,
                                showSafeZoneGuides = state.showSafeZoneGuides,
                                isPlaying = state.isPlayingPreview,
                                previewTimeSec = state.previewTimeSec,
                                isExportingMp4 = state.isExportingMp4,
                                exportProgress = state.exportProgress,
                                exportStatusMessage = state.exportStatusMessage,
                                lastExportedMp4 = state.lastExportedMp4,
                                frameRenderer = viewModel.frameRenderer,
                                onTogglePlaySingle = {
                                    if (state.isPlayingPreview) {
                                        viewModel.stopPreviewPlayback()
                                    } else {
                                        viewModel.startPreviewPlayback(playAll = false)
                                    }
                                },
                                onPlayAllScenes = { viewModel.startPreviewPlayback(playAll = true) },
                                onSeekPreview = viewModel::seekPreview,
                                onToggleSubtitles = viewModel::toggleSubtitles,
                                onToggleSafeZoneGuides = viewModel::toggleSafeZoneGuides,
                                onUpdateCrop = { crop ->
                                    selectedScene?.let { viewModel.updateSceneCrop(it.id, crop) }
                                },
                                onResetSafeCrop = {
                                    selectedScene?.let { viewModel.resetSceneCropToSafeCenter(it.id) }
                                },
                                onRenderSingleScene = {
                                    selectedScene?.let { viewModel.renderSingleScene(it.id) }
                                },
                                onRenderAllScenes = viewModel::renderAllScenes,
                                onExportMp4 = viewModel::exportToMp4,
                                onSaveMp4ToUri = viewModel::saveExportedMp4ToUserUri,
                                onShareMp4Intent = viewModel::buildShareMp4Intent
                            )
                        }

                        // Right Column: Scene Inspector
                        Column(
                            modifier = Modifier
                                .weight(1.1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                        ) {
                            val selectedScene = state.selectedScene
                            val sceneNum = state.draft.scenes.indexOfFirst { it.id == selectedScene?.id } + 1
                            SceneInspectorPanel(
                                scene = selectedScene,
                                sceneNumber = sceneNum.coerceAtLeast(1),
                                characters = state.draft.characters,
                                aspectRatio = state.draft.aspectRatio,
                                onAssignSpeaker = { charId ->
                                    selectedScene?.let { viewModel.assignSceneSpeaker(it.id, charId) }
                                },
                                onToggleAppearingCharacter = { charId ->
                                    selectedScene?.let { viewModel.toggleAppearingCharacter(it.id, charId) }
                                },
                                onUpdateDialogueAndAction = { dlg, act, shot ->
                                    selectedScene?.let {
                                        viewModel.updateSceneDialogueAndAction(it.id, dlg, act, shot)
                                    }
                                },
                                onUpdateCrop = { crop ->
                                    selectedScene?.let { viewModel.updateSceneCrop(it.id, crop) }
                                },
                                onResetCrop = {
                                    selectedScene?.let { viewModel.resetSceneCropToSafeCenter(it.id) }
                                },
                                onAddActionCue = { phrase, ratio, desc, gesture ->
                                    selectedScene?.let {
                                        viewModel.addActionCueToScene(it.id, phrase, ratio, desc, gesture)
                                    }
                                },
                                onRemoveActionCue = { cueId ->
                                    selectedScene?.let { viewModel.removeActionCueFromScene(it.id, cueId) }
                                },
                                onRenderSingleScene = {
                                    selectedScene?.let { viewModel.renderSingleScene(it.id) }
                                }
                            )
                        }
                    }
                } else {
                    // Phone / Compact Step-by-Step Layout
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        when (state.currentMobileStep) {
                            0 -> {
                                ProjectSetupStep(
                                    draft = state.draft,
                                    onUpdateProjectName = viewModel::updateProjectName,
                                    onSelectAspectRatio = viewModel::updateAspectRatio,
                                    onSelectMotionMode = viewModel::updateMotionServiceMode,
                                    onAddCharacterPhotos = viewModel::addUploadedCharacterPhotos,
                                    onReplaceCharacterPhoto = viewModel::replaceCharacterPhoto,
                                    onUpdateCharacter = viewModel::updateCharacter,
                                    onRemoveCharacter = viewModel::removeCharacter,
                                    onUpdateRawScript = viewModel::updateRawScript,
                                    onSplitScriptWithAi = viewModel::splitScriptWithAi,
                                    onResetSampleProject = viewModel::resetToSampleProject
                                )
                            }
                            1 -> {
                                val selectedScene = state.selectedScene
                                val sceneNum = state.draft.scenes.indexOfFirst { it.id == selectedScene?.id } + 1
                                SceneListPanel(
                                    scenes = state.draft.scenes,
                                    characters = state.draft.characters,
                                    aspectRatio = state.draft.aspectRatio,
                                    selectedSceneId = state.selectedSceneId,
                                    onSelectScene = viewModel::selectScene,
                                    onAddScene = viewModel::addNewScene,
                                    onDeleteScene = viewModel::deleteScene,
                                    onMoveSceneUp = { id -> viewModel.moveScene(id, -1) },
                                    onMoveSceneDown = { id -> viewModel.moveScene(id, 1) },
                                    onAssignSpeaker = viewModel::assignSceneSpeaker,
                                    onMarkIntentionalDuplicate = viewModel::markDuplicateAsIntentional,
                                    onRenderSingleScene = viewModel::renderSingleScene
                                )
                                SceneInspectorPanel(
                                    scene = selectedScene,
                                    sceneNumber = sceneNum.coerceAtLeast(1),
                                    characters = state.draft.characters,
                                    aspectRatio = state.draft.aspectRatio,
                                    onAssignSpeaker = { charId ->
                                        selectedScene?.let { viewModel.assignSceneSpeaker(it.id, charId) }
                                    },
                                    onToggleAppearingCharacter = { charId ->
                                        selectedScene?.let { viewModel.toggleAppearingCharacter(it.id, charId) }
                                    },
                                    onUpdateDialogueAndAction = { dlg, act, shot ->
                                        selectedScene?.let {
                                            viewModel.updateSceneDialogueAndAction(it.id, dlg, act, shot)
                                        }
                                    },
                                    onUpdateCrop = { crop ->
                                        selectedScene?.let { viewModel.updateSceneCrop(it.id, crop) }
                                    },
                                    onResetCrop = {
                                        selectedScene?.let { viewModel.resetSceneCropToSafeCenter(it.id) }
                                    },
                                    onAddActionCue = { phrase, ratio, desc, gesture ->
                                        selectedScene?.let {
                                            viewModel.addActionCueToScene(it.id, phrase, ratio, desc, gesture)
                                        }
                                    },
                                    onRemoveActionCue = { cueId ->
                                        selectedScene?.let { viewModel.removeActionCueFromScene(it.id, cueId) }
                                    },
                                    onRenderSingleScene = {
                                        selectedScene?.let { viewModel.renderSingleScene(it.id) }
                                    }
                                )
                            }
                            else -> {
                                val selectedScene = state.selectedScene
                                val sceneNum = state.draft.scenes.indexOfFirst { it.id == selectedScene?.id } + 1
                                VideoPreviewCanvas(
                                    scene = selectedScene,
                                    allScenes = state.draft.scenes,
                                    characters = state.draft.characters,
                                    aspectRatio = state.draft.aspectRatio,
                                    motionServiceMode = state.draft.motionServiceMode,
                                    subtitlesEnabled = state.draft.subtitlesEnabled,
                                    showSafeZoneGuides = state.showSafeZoneGuides,
                                    isPlaying = state.isPlayingPreview,
                                    previewTimeSec = state.previewTimeSec,
                                    isExportingMp4 = state.isExportingMp4,
                                    exportProgress = state.exportProgress,
                                    exportStatusMessage = state.exportStatusMessage,
                                    lastExportedMp4 = state.lastExportedMp4,
                                    frameRenderer = viewModel.frameRenderer,
                                    onTogglePlaySingle = {
                                        if (state.isPlayingPreview) {
                                            viewModel.stopPreviewPlayback()
                                        } else {
                                            viewModel.startPreviewPlayback(playAll = false)
                                        }
                                    },
                                    onPlayAllScenes = { viewModel.startPreviewPlayback(playAll = true) },
                                    onSeekPreview = viewModel::seekPreview,
                                    onToggleSubtitles = viewModel::toggleSubtitles,
                                    onToggleSafeZoneGuides = viewModel::toggleSafeZoneGuides,
                                    onUpdateCrop = { crop ->
                                        selectedScene?.let { viewModel.updateSceneCrop(it.id, crop) }
                                    },
                                    onResetSafeCrop = {
                                        selectedScene?.let { viewModel.resetSceneCropToSafeCenter(it.id) }
                                    },
                                    onRenderSingleScene = {
                                        selectedScene?.let { viewModel.renderSingleScene(it.id) }
                                    },
                                    onRenderAllScenes = viewModel::renderAllScenes,
                                    onExportMp4 = viewModel::exportToMp4,
                                    onSaveMp4ToUri = viewModel::saveExportedMp4ToUserUri,
                                    onShareMp4Intent = viewModel::buildShareMp4Intent
                                )
                                SceneInspectorPanel(
                                    scene = selectedScene,
                                    sceneNumber = sceneNum.coerceAtLeast(1),
                                    characters = state.draft.characters,
                                    aspectRatio = state.draft.aspectRatio,
                                    onAssignSpeaker = { charId ->
                                        selectedScene?.let { viewModel.assignSceneSpeaker(it.id, charId) }
                                    },
                                    onToggleAppearingCharacter = { charId ->
                                        selectedScene?.let { viewModel.toggleAppearingCharacter(it.id, charId) }
                                    },
                                    onUpdateDialogueAndAction = { dlg, act, shot ->
                                        selectedScene?.let {
                                            viewModel.updateSceneDialogueAndAction(it.id, dlg, act, shot)
                                        }
                                    },
                                    onUpdateCrop = { crop ->
                                        selectedScene?.let { viewModel.updateSceneCrop(it.id, crop) }
                                    },
                                    onResetCrop = {
                                        selectedScene?.let { viewModel.resetSceneCropToSafeCenter(it.id) }
                                    },
                                    onAddActionCue = { phrase, ratio, desc, gesture ->
                                        selectedScene?.let {
                                            viewModel.addActionCueToScene(it.id, phrase, ratio, desc, gesture)
                                        }
                                    },
                                    onRemoveActionCue = { cueId ->
                                        selectedScene?.let { viewModel.removeActionCueFromScene(it.id, cueId) }
                                    },
                                    onRenderSingleScene = {
                                        selectedScene?.let { viewModel.renderSingleScene(it.id) }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioTopBar(
    state: StudioUiState,
    isDesktopOrTablet: Boolean,
    onSelectAspectRatio: (AspectRatioOption) -> Unit,
    onToggleProjectDrawer: () -> Unit,
    onSplitWithAi: () -> Unit
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        title = {
            Column {
                Text(
                    text = "Ảnh thành Video AI",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${state.draft.projectName} • ${state.draft.characters.size} nhân vật • ${state.draft.scenes.size} cảnh (${state.draft.aspectRatio.label})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        actions = {
            if (isDesktopOrTablet) {
                OutlinedButton(
                    onClick = onToggleProjectDrawer,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .testTag("toggle_project_drawer_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (state.showProjectDrawerOnExpanded) {
                            "Thu gọn Kịch bản & Ảnh"
                        } else {
                            "Mở Kịch bản & Ảnh nhân vật"
                        }
                    )
                }

                OutlinedButton(
                    onClick = onSplitWithAi,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .testTag("top_bar_ai_split_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Phân cảnh bằng AI")
                }
            }
        }
    )
}

@Composable
private fun MobileStepNavigationBar(
    currentStep: Int,
    sceneCount: Int,
    onSelectStep: (Int) -> Unit
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        NavigationBarItem(
            selected = currentStep == 0,
            onClick = { onSelectStep(0) },
            icon = {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = "Bước 1: Dự án và Kịch bản"
                )
            },
            label = { Text("1. Dự án & Ảnh") },
            modifier = Modifier.testTag("nav_step_1_project")
        )
        NavigationBarItem(
            selected = currentStep == 1,
            onClick = { onSelectStep(1) },
            icon = {
                Icon(
                    imageVector = Icons.Default.MovieFilter,
                    contentDescription = "Bước 2: Phân cảnh"
                )
            },
            label = { Text("2. Phân cảnh ($sceneCount)") },
            modifier = Modifier.testTag("nav_step_2_scenes")
        )
        NavigationBarItem(
            selected = currentStep == 2,
            onClick = { onSelectStep(2) },
            icon = {
                Icon(
                    imageVector = Icons.Default.MovieCreation,
                    contentDescription = "Bước 3: Xem trước và Xuất MP4"
                )
            },
            label = { Text("3. Xem & Xuất MP4") },
            modifier = Modifier.testTag("nav_step_3_preview")
        )
    }
}

@Composable
private fun AiStatusBanner(
    status: AiTaskStatus,
    onDismiss: () -> Unit
) {
    if (status is AiTaskStatus.Idle) return

    val (bgColor, borderColor, text) = when (status) {
        is AiTaskStatus.Running -> Triple(
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
            MaterialTheme.colorScheme.secondary,
            status.message
        )
        is AiTaskStatus.Success -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            EmeraldSuccess,
            status.message
        )
        is AiTaskStatus.Error -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error,
            status.message
        )
        AiTaskStatus.Idle -> return
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("ai_status_banner"),
        color = bgColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (status is AiTaskStatus.Running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (status !is AiTaskStatus.Running) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng thông báo",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
