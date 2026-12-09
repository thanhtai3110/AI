package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.media.ExportedMp4Result
import com.example.media.SceneFrameRenderer
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.CropTransform
import com.example.model.MotionServiceMode
import com.example.model.VideoScene
import com.example.ui.theme.AmberGold
import com.example.ui.theme.EmeraldSuccess
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoPreviewCanvas(
    scene: VideoScene?,
    allScenes: List<VideoScene>,
    characters: List<CharacterProfile>,
    aspectRatio: AspectRatioOption,
    motionServiceMode: MotionServiceMode,
    subtitlesEnabled: Boolean,
    showSafeZoneGuides: Boolean,
    isPlaying: Boolean,
    previewTimeSec: Float,
    isExportingMp4: Boolean,
    exportProgress: Float,
    exportStatusMessage: String,
    lastExportedMp4: ExportedMp4Result?,
    frameRenderer: SceneFrameRenderer,
    onTogglePlaySingle: () -> Unit,
    onPlayAllScenes: () -> Unit,
    onSeekPreview: (Float) -> Unit,
    onToggleSubtitles: (Boolean) -> Unit,
    onToggleSafeZoneGuides: () -> Unit,
    onUpdateCrop: (CropTransform) -> Unit,
    onResetSafeCrop: () -> Unit,
    onRenderSingleScene: () -> Unit,
    onRenderAllScenes: () -> Unit,
    onExportMp4: () -> Unit,
    onSaveMp4ToUri: (android.net.Uri) -> Unit,
    onShareMp4Intent: () -> android.content.Intent?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val createMp4DocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4")
    ) { uri ->
        if (uri != null) {
            onSaveMp4ToUri(uri)
        }
    }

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
            // 1. Top Preview Header & Active Engine Mode Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val sceneTitle = if (scene != null) {
                        val idx = allScenes.indexOfFirst { it.id == scene.id } + 1
                        "Bản xem trước • Cảnh $idx/${allScenes.size} (${aspectRatio.label})"
                    } else {
                        "Bản xem trước (${aspectRatio.label})"
                    }
                    Text(
                        text = sceneTitle,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = motionServiceMode.badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                OutlinedButton(
                    onClick = onToggleSafeZoneGuides,
                    modifier = Modifier.testTag("toggle_safe_zone_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CropFree,
                        contentDescription = "Khung an toàn",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (showSafeZoneGuides) "Ẩn khung cắt" else "Hiện khung cắt")
                }
            }

            // 2. Interactive Aspect-Ratio Canvas Preview with Drag-to-Pan Crop Adjustment
            if (scene != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 210.dp, max = 380.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .aspectRatio(aspectRatio.ratioValue)
                            .fillMaxSize()
                            .pointerInput(scene.id, scene.cropTransform) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val w = size.width.coerceAtLeast(1).toFloat()
                                    val h = size.height.coerceAtLeast(1).toFloat()
                                    val current = scene.cropTransform
                                    onUpdateCrop(
                                        current.copy(
                                            panX = (current.panX + dragAmount.x / w).coerceIn(-0.45f, 0.45f),
                                            panY = (current.panY + dragAmount.y / h).coerceIn(-0.45f, 0.45f)
                                        )
                                    )
                                }
                            }
                            .testTag("video_preview_canvas")
                    ) {
                        frameRenderer.renderFrame(
                            canvas = drawContext.canvas.nativeCanvas,
                            width = size.width,
                            height = size.height,
                            scene = scene,
                            allCharacters = characters,
                            localTimeSec = previewTimeSec,
                            subtitlesEnabled = subtitlesEnabled,
                            showSafeZoneOverlay = showSafeZoneGuides
                        )
                    }
                }

                // Safe Zone Warning or Confirmation Strip (Drag to re-frame faces & hands)
                val outOfSafe = scene.cropTransform.isOutOfSafeZone(aspectRatio)
                Surface(
                    color = if (outOfSafe) {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (outOfSafe) AmberGold else MaterialTheme.colorScheme.outline
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (outOfSafe) {
                                    Icons.Default.WarningAmber
                                } else {
                                    Icons.Default.CenterFocusStrong
                                },
                                contentDescription = null,
                                tint = if (outOfSafe) AmberGold else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${scene.cropTransform.safeZoneHint(aspectRatio)} • Kéo trực tiếp trên khung hình để chỉnh vị trí",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        if (scene.cropTransform.panX != 0f || scene.cropTransform.panY != -0.02f || scene.cropTransform.zoom != 1.0f) {
                            TextButton(
                                onClick = onResetSafeCrop,
                                modifier = Modifier.testTag("reset_safe_crop_button")
                            ) {
                                Text("Căn giữa an toàn")
                            }
                        }
                    }
                }

                // 3. Playback Scrubber & Play/Pause Controls
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onTogglePlaySingle,
                            modifier = Modifier.testTag("preview_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Tạm dừng" else "Phát cảnh"
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isPlaying) "Dừng" else "Phát cảnh")
                        }

                        OutlinedButton(
                            onClick = onPlayAllScenes,
                            modifier = Modifier.testTag("preview_play_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Phát toàn bộ",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Phát liền mạch ${allScenes.size} cảnh")
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1fs / %.1fs",
                                previewTimeSec,
                                scene.durationSec
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    Slider(
                        value = previewTimeSec.coerceIn(0f, scene.durationSec.coerceAtLeast(1f)),
                        onValueChange = onSeekPreview,
                        valueRange = 0f..scene.durationSec.coerceAtLeast(1f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("preview_timeline_slider")
                    )
                }
            }

            // 4. Vietnamese Subtitles Toggle Switch
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Subtitles,
                            contentDescription = "Phụ đề tiếng Việt",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "Phụ đề tiếng Việt trong video & MP4",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (subtitlesEnabled) {
                                    "Đang BẬT: Hiển thị tên người nói và câu thoại tiếng Việt"
                                } else {
                                    "Đang TẮT: Xuất video MP4 chỉ có hình ảnh & âm thanh giọng nói"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Switch(
                        checked = subtitlesEnabled,
                        onCheckedChange = onToggleSubtitles,
                        modifier = Modifier.testTag("subtitles_toggle_switch")
                    )
                }
            }

            // 5. Three Required Action Buttons: “Tạo thử cảnh này”, “Tạo toàn bộ video”, “Xuất MP4”
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onRenderSingleScene,
                    enabled = !isExportingMp4 && scene != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn_tao_thu_canh_nay")
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tạo thử cảnh này", fontWeight = FontWeight.SemiBold)
                }

                FilledTonalButton(
                    onClick = onRenderAllScenes,
                    enabled = !isExportingMp4 && allScenes.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn_tao_toan_bo_video")
                ) {
                    Icon(
                        imageVector = Icons.Default.MovieCreation,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tạo toàn bộ video", fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = onExportMp4,
                    enabled = !isExportingMp4 && allScenes.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn_xuat_mp4")
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Xuất MP4", fontWeight = FontWeight.Bold)
                }
            }

            // 6. MP4 Export Progress & Download/Share Result Card
            if (isExportingMp4) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = exportStatusMessage,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        LinearProgressIndicator(
                            progress = { exportProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else if (lastExportedMp4 != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.5.dp, EmeraldSuccess)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldSuccess
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Đã tạo xong video MP4 có âm thanh tiếng Việt!",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = EmeraldSuccess
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Tệp: %s • %s • Thời lượng: %.1fs • Phụ đề: %s • Kích thước: %d KB",
                                        lastExportedMp4.mp4File.name,
                                        lastExportedMp4.resolutionLabel,
                                        lastExportedMp4.totalDurationSec,
                                        if (lastExportedMp4.subtitlesIncluded) "BẬT" else "TẮT",
                                        (lastExportedMp4.mp4File.length() / 1024L).coerceAtLeast(1L)
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    createMp4DocumentLauncher.launch(lastExportedMp4.mp4File.name)
                                },
                                modifier = Modifier.testTag("save_mp4_to_device_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Tải MP4 về thư mục")
                            }

                            OutlinedButton(
                                onClick = {
                                    val intent = onShareMp4Intent()
                                    if (intent != null) {
                                        context.startActivity(
                                            android.content.Intent.createChooser(intent, "Chia sẻ video MP4")
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("share_mp4_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Chia sẻ / Mở MP4")
                            }
                        }
                    }
                }
            }
        }
    }
}
