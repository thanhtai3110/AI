package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.SceneRenderStatus
import com.example.model.VideoScene
import com.example.ui.theme.AmberGold
import com.example.ui.theme.EmeraldSuccess
import java.util.Locale

@Composable
fun SceneListPanel(
    scenes: List<VideoScene>,
    characters: List<CharacterProfile>,
    aspectRatio: AspectRatioOption,
    selectedSceneId: String,
    onSelectScene: (String) -> Unit,
    onAddScene: (Boolean) -> Unit,
    onDeleteScene: (String) -> Unit,
    onMoveSceneUp: (String) -> Unit,
    onMoveSceneDown: (String) -> Unit,
    onAssignSpeaker: (String, String) -> Unit,
    onMarkIntentionalDuplicate: (String, Boolean) -> Unit,
    onRenderSingleScene: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header with scene count, total duration & Add Scene buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val totalSec = scenes.sumOf { it.durationSec.toDouble() }.toFloat()
            Column {
                Text(
                    text = "Danh sách phân cảnh (${scenes.size} cảnh)",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Tổng thời lượng âm thanh: %.1f giây • Khung %s",
                        totalSec,
                        aspectRatio.label
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onAddScene(true) },
                    modifier = Modifier.testTag("duplicate_scene_test_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Nhân bản cảnh để kiểm tra duyệt trùng",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Nhân bản")
                }

                Button(
                    onClick = { onAddScene(false) },
                    modifier = Modifier.testTag("add_new_scene_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Thêm cảnh mới",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Thêm cảnh")
                }
            }
        }

        // Scene cards
        scenes.forEachIndexed { index, scene ->
            val isSelected = scene.id == selectedSceneId
            SceneItemCard(
                index = index,
                totalCount = scenes.size,
                scene = scene,
                characters = characters,
                aspectRatio = aspectRatio,
                isSelected = isSelected,
                onSelect = { onSelectScene(scene.id) },
                onMoveUp = { onMoveSceneUp(scene.id) },
                onMoveDown = { onMoveSceneDown(scene.id) },
                onDelete = { onDeleteScene(scene.id) },
                onAssignSpeaker = { charId -> onAssignSpeaker(scene.id, charId) },
                onMarkIntentionalDuplicate = { keep -> onMarkIntentionalDuplicate(scene.id, keep) },
                onRenderSingle = { onRenderSingleScene(scene.id) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneItemCard(
    index: Int,
    totalCount: Int,
    scene: VideoScene,
    characters: List<CharacterProfile>,
    aspectRatio: AspectRatioOption,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onAssignSpeaker: (String) -> Unit,
    onMarkIntentionalDuplicate: (Boolean) -> Unit,
    onRenderSingle: () -> Unit
) {
    val speaker = characters.firstOrNull { it.id == scene.speakerCharacterId }
    val appearingChars = scene.appearingCharacterIds
        .mapNotNull { id -> characters.firstOrNull { it.id == id } }
        .ifEmpty { listOfNotNull(speaker) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .testTag("scene_card_${index + 1}"),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = when {
                scene.isSpeakerUnclear -> AmberGold
                scene.isDuplicateFlagged && !scene.keepIntentionalDuplicate -> AmberGold
                isSelected -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outline
            }
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top bar: Scene Number, Duration, Shot Type, Reorder & Delete buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Cảnh ${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = String.format(Locale.US, "%.1fs", scene.durationSec),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${scene.shotType.displayName} (${aspectRatio.label})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = index > 0,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("scene_move_up_${index + 1}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowUpward,
                            contentDescription = "Đổi thứ tự cảnh lên trên",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = index < totalCount - 1,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("scene_move_down_${index + 1}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = "Đổi thứ tự cảnh xuống dưới",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (totalCount > 1) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("scene_delete_${index + 1}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Xóa cảnh này",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Reference photos & Appearing Characters + Speaker badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Overlapping reference photo thumbnails
                Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                    appearingChars.forEach { ch ->
                        val isSpk = ch.id == scene.speakerCharacterId && !scene.isSpeakerUnclear
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                        ) {
                            when {
                                !ch.imageUriString.isNullOrBlank() -> {
                                    AsyncImage(
                                        model = Uri.parse(ch.imageUriString),
                                        contentDescription = ch.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.matchParentSize()
                                    )
                                }
                                ch.drawableResId != null && ch.drawableResId != 0 -> {
                                    Image(
                                        painter = painterResource(id = ch.drawableResId),
                                        contentDescription = ch.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.matchParentSize()
                                    )
                                }
                            }
                            if (isSpk) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    val speakerLabel = if (scene.isSpeakerUnclear || speaker == null) {
                        "⚠️ Chưa rõ người nói (Vui lòng chọn bên dưới)"
                    } else {
                        "Người nói: ${speaker.name} (Chỉ ${speaker.name} cử động miệng)"
                    }
                    Text(
                        text = speakerLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (scene.isSpeakerUnclear || speaker == null) {
                            AmberGold
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Text(
                        text = "Xuất hiện: ${appearingChars.joinToString(", ") { it.name }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // If Speaker is unclear, show prominent quick-selection pills right on the scene card!
            if (scene.isSpeakerUnclear || speaker == null) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AmberGold)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.HelpOutline,
                                contentDescription = null,
                                tint = AmberGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Câu thoại này chưa rõ ai nói. Chọn người nói:",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            characters.forEach { ch ->
                                AssistChip(
                                    onClick = { onAssignSpeaker(ch.id) },
                                    label = { Text(ch.name) },
                                    modifier = Modifier.testTag("assign_speaker_${scene.id}_${ch.id}")
                                )
                            }
                        }
                    }
                }
            }

            // Original Dialogue (100% preserved)
            Surface(
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "“${scene.originalDialogue}”",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Hành động: ${scene.actionSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Action-to-Dialogue Timeline Cues preview badges
            if (scene.actionCues.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    scene.actionCues.forEach { cue ->
                        val cueSec = cue.startRatio * scene.durationSec
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.1fs [%s]: %s",
                                    cueSec,
                                    cue.triggerPhrase.ifBlank { "Bắt đầu" },
                                    cue.description
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Duplicate Detection Warning Banner (with "Giữ đoạn lặp có chủ ý" vs "Xóa cảnh trùng")
            if (scene.isDuplicateFlagged) {
                Surface(
                    color = if (scene.keepIntentionalDuplicate) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f)
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (scene.keepIntentionalDuplicate) MaterialTheme.colorScheme.secondary else AmberGold
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = "Cảnh báo trùng lặp",
                                tint = if (scene.keepIntentionalDuplicate) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    AmberGold
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (scene.keepIntentionalDuplicate) {
                                    "Đã duyệt: Giữ đoạn lặp có chủ ý (${scene.duplicateReason.orEmpty()})"
                                } else {
                                    "Phát hiện trùng lặp: ${scene.duplicateReason ?: "Câu thoại hoặc đoạn clip bị trùng"}"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(
                                onClick = {
                                    onMarkIntentionalDuplicate(!scene.keepIntentionalDuplicate)
                                },
                                label = {
                                    Text(
                                        if (scene.keepIntentionalDuplicate) {
                                            "Bỏ đánh dấu lặp có chủ ý"
                                        } else {
                                            "Giữ đoạn lặp có chủ ý"
                                        }
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(),
                                modifier = Modifier.testTag("keep_duplicate_button_${index + 1}")
                            )
                            if (!scene.keepIntentionalDuplicate && totalCount > 1) {
                                AssistChip(
                                    onClick = onDelete,
                                    label = { Text("Xóa cảnh trùng") },
                                    modifier = Modifier.testTag("remove_duplicate_button_${index + 1}")
                                )
                            }
                        }
                    }
                }
            }

            // Bottom row: Per-scene Render Status & "Tạo thử cảnh này" / "Thử lại" button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    when (scene.renderStatus) {
                        SceneRenderStatus.READY -> {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldSuccess,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (scene.renderRevision > 0) {
                                    "${scene.renderStatus.label} (Bản #${scene.renderRevision + 1})"
                                } else {
                                    scene.renderStatus.label
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldSuccess
                            )
                        }
                        SceneRenderStatus.GENERATING -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = scene.renderStatus.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        SceneRenderStatus.FAILED -> {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = scene.renderErrorMessage ?: scene.renderStatus.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        SceneRenderStatus.NOT_RENDERED -> {
                            Text(
                                text = scene.renderStatus.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                TextButton(
                    onClick = onRenderSingle,
                    modifier = Modifier.testTag("render_single_scene_card_${index + 1}")
                ) {
                    Icon(
                        imageVector = if (scene.renderStatus == SceneRenderStatus.FAILED) {
                            Icons.Default.Refresh
                        } else {
                            Icons.Default.PlayCircleOutline
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        if (scene.renderStatus == SceneRenderStatus.FAILED) {
                            "Thử lại cảnh này"
                        } else {
                            "Tạo lại cảnh này"
                        }
                    )
                }
            }
        }
    }
}
