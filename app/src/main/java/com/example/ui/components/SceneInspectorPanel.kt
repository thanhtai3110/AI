package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.CropTransform
import com.example.model.GestureType
import com.example.model.ShotType
import com.example.model.VideoScene
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SceneInspectorPanel(
    scene: VideoScene?,
    sceneNumber: Int,
    characters: List<CharacterProfile>,
    aspectRatio: AspectRatioOption,
    onAssignSpeaker: (String) -> Unit,
    onToggleAppearingCharacter: (String) -> Unit,
    onUpdateDialogueAndAction: (String, String, ShotType) -> Unit,
    onUpdateCrop: (CropTransform) -> Unit,
    onResetCrop: () -> Unit,
    onAddActionCue: (String, Float, String, GestureType) -> Unit,
    onRemoveActionCue: (String) -> Unit,
    onRenderSingleScene: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (scene == null) return

    var newTriggerPhrase by remember(scene.id) { mutableStateOf("") }
    var newCueDescription by remember(scene.id) { mutableStateOf("") }
    var newCueRatio by remember(scene.id) { mutableFloatStateOf(0.35f) }
    var newCueGesture by remember(scene.id) { mutableStateOf(GestureType.POINT_AT) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Chỉnh sửa chi tiết • Cảnh $sceneNumber",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Sửa lời thoại, hành động theo mốc thời gian & khung hình",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(
                    onClick = onRenderSingleScene,
                    modifier = Modifier.testTag("inspector_regenerate_scene_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Tạo lại cảnh $sceneNumber")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // 1. Speaker Selection (Only this character moves their mouth!)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Người nói (Chỉ nhân vật này chuyển động miệng):",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    characters.forEach { ch ->
                        val isSpeaker = scene.speakerCharacterId == ch.id && !scene.isSpeakerUnclear
                        FilterChip(
                            selected = isSpeaker,
                            onClick = { onAssignSpeaker(ch.id) },
                            label = { Text("${ch.name} (${ch.voicePreset.displayName.substringBefore('(').trim()})") },
                            modifier = Modifier.testTag("inspector_speaker_chip_${ch.id}")
                        )
                    }
                }
            }

            // 2. Appearing Characters Selection (Other characters listen & react naturally)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Nhân vật xuất hiện trong cảnh (Các nhân vật không nói sẽ lắng nghe & phản ứng tự nhiên):",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    characters.forEach { ch ->
                        val isAppearing = ch.id in scene.appearingCharacterIds
                        FilterChip(
                            selected = isAppearing,
                            onClick = { onToggleAppearingCharacter(ch.id) },
                            label = { Text(ch.name) },
                            modifier = Modifier.testTag("inspector_appearing_chip_${ch.id}")
                        )
                    }
                }
            }

            // 3. Original Dialogue & Shot Type
            OutlinedTextField(
                value = scene.originalDialogue,
                onValueChange = { updatedText ->
                    onUpdateDialogueAndAction(updatedText, scene.actionSummary, scene.shotType)
                },
                label = { Text("Lời thoại gốc (Thời lượng âm thanh tự động cập nhật khi Tạo lại)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("inspector_dialogue_input")
            )

            OutlinedTextField(
                value = scene.actionSummary,
                onValueChange = { updatedAction ->
                    onUpdateDialogueAndAction(scene.originalDialogue, updatedAction, scene.shotType)
                },
                label = { Text("Mô tả hành động tổng quan của cảnh") },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("inspector_action_summary_input")
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Kiểu khung hình (Shot Type):",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShotType.entries.forEach { shot ->
                        FilterChip(
                            selected = scene.shotType == shot,
                            onClick = {
                                onUpdateDialogueAndAction(scene.originalDialogue, scene.actionSummary, shot)
                            },
                            label = { Text(shot.displayName) },
                            modifier = Modifier.testTag("inspector_shot_type_${shot.name.lowercase()}")
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // 4. Action-to-Phrase / Timestamp Cues Editor
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Gesture,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Gắn hành động với câu thoại hoặc mốc thời gian",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                scene.actionCues.forEach { cue ->
                    val sec = cue.startRatio * scene.durationSec
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Mốc %.1fs • Cụm từ: “%s” (%s)",
                                        sec,
                                        cue.triggerPhrase.ifBlank { "Khi bắt đầu nói" },
                                        cue.gestureType.vietnameseName
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = cue.description,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            IconButton(
                                onClick = { onRemoveActionCue(cue.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Xóa mốc hành động",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Add new action cue box
                Surface(
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Thêm mốc cử chỉ gắn với cụm từ:",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newTriggerPhrase,
                                onValueChange = { newTriggerPhrase = it },
                                label = { Text("Cụm từ (VD: ngồi đây nhé)") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("new_cue_phrase_input")
                            )
                            OutlinedTextField(
                                value = newCueDescription,
                                onValueChange = { newCueDescription = it },
                                label = { Text("Hành động (VD: chỉ vào ghế)") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("new_cue_desc_input")
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            GestureType.entries.forEach { gType ->
                                FilterChip(
                                    selected = newCueGesture == gType,
                                    onClick = { newCueGesture = gType },
                                    label = { Text(gType.vietnameseName) }
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Mốc: %.1fs",
                                    newCueRatio * scene.durationSec
                                ),
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = newCueRatio,
                                onValueChange = { newCueRatio = it },
                                valueRange = 0f..0.92f,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    if (newCueDescription.isNotBlank() || newTriggerPhrase.isNotBlank()) {
                                        onAddActionCue(
                                            newTriggerPhrase.ifBlank { "Khi nói" },
                                            newCueRatio,
                                            newCueDescription.ifBlank { newCueGesture.vietnameseName },
                                            newCueGesture
                                        )
                                        newTriggerPhrase = ""
                                        newCueDescription = ""
                                    }
                                },
                                modifier = Modifier.testTag("add_cue_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Gắn cử chỉ")
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // 5. Safe Zone Frame & Crop Sliders (Pan X, Pan Y, Zoom)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Chỉnh vùng cắt & Khung an toàn mặt/tay (${aspectRatio.label})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    OutlinedButton(
                        onClick = onResetCrop,
                        modifier = Modifier.testTag("inspector_reset_crop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CenterFocusStrong,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Đặt lại khung")
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Kéo ngang (X)",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(96.dp)
                    )
                    Slider(
                        value = scene.cropTransform.panX,
                        onValueChange = { x ->
                            onUpdateCrop(scene.cropTransform.copy(panX = x))
                        },
                        valueRange = -0.45f..0.45f,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("slider_crop_pan_x")
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Kéo dọc (Y)",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(96.dp)
                    )
                    Slider(
                        value = scene.cropTransform.panY,
                        onValueChange = { y ->
                            onUpdateCrop(scene.cropTransform.copy(panY = y))
                        },
                        valueRange = -0.45f..0.45f,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("slider_crop_pan_y")
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Thu phóng (${String.format(Locale.US, "%.0f%%", scene.cropTransform.zoom * 100)})",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(96.dp)
                    )
                    Slider(
                        value = scene.cropTransform.zoom,
                        onValueChange = { z ->
                            onUpdateCrop(scene.cropTransform.copy(zoom = z))
                        },
                        valueRange = 0.80f..1.55f,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("slider_crop_zoom")
                    )
                }
            }
        }
    }
}
