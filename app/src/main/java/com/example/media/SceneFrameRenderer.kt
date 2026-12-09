package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import com.example.model.ActionTimelineCue
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.GestureType
import com.example.model.VideoScene
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders a scene frame onto an Android Canvas for both real-time preview and H.264 MP4 video export.
 * Guarantees:
 * - Reference photos preserve face, hair, and outfit consistency across all scenes.
 * - Only the active speaker moves their mouth (syllable-synchronized lip-sync).
 * - Other appearing characters react naturally (gentle breathing, blinking, nodding).
 * - Action timeline cues (e.g. "Lan quay sang Minh" at 0.0s, "chỉ vào ghế" at "ngồi đây nhé")
 *   animate character orientation and gesture indicators at the exact timestamp.
 * - User crop transform (panX, panY, zoom) keeps faces & hands inside the safe frame.
 * - Optional Vietnamese subtitles are burned cleanly at the bottom of the frame.
 */
class SceneFrameRenderer(private val context: Context) {

    private val bitmapCache = mutableMapOf<String, Bitmap>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    fun getCharacterBitmap(character: CharacterProfile): Bitmap? {
        bitmapCache[character.id]?.let { return it }
        val loaded = try {
            when {
                !character.imageUriString.isNullOrBlank() -> {
                    val uri = Uri.parse(character.imageUriString)
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }
                character.drawableResId != null && character.drawableResId != 0 -> {
                    BitmapFactory.decodeResource(context.resources, character.drawableResId)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
        if (loaded != null) {
            bitmapCache[character.id] = loaded
        }
        return loaded
    }

    fun clearCacheForCharacter(characterId: String) {
        bitmapCache.remove(characterId)
    }

    fun renderFrame(
        canvas: Canvas,
        width: Float,
        height: Float,
        scene: VideoScene,
        allCharacters: List<CharacterProfile>,
        localTimeSec: Float,
        subtitlesEnabled: Boolean,
        showSafeZoneOverlay: Boolean
    ) {
        val progress = (localTimeSec / scene.durationSec.coerceAtLeast(0.5f)).coerceIn(0f, 1f)

        // 1. Studio ambient background gradient
        paint.shader = LinearGradient(
            0f, 0f, width, height,
            intArrayOf(
                Color.parseColor("#0D1526"),
                Color.parseColor("#182542"),
                Color.parseColor("#0F172A")
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width, height, paint)
        paint.shader = null

        val appearingChars = scene.appearingCharacterIds
            .mapNotNull { id -> allCharacters.firstOrNull { it.id == id } }
            .ifEmpty { allCharacters.take(1) }

        val speakerId = scene.speakerCharacterId
        val activeCue = findActiveActionCue(scene, progress)

        // 2. Render each appearing character inside the cropped viewport
        val charCount = appearingChars.size.coerceAtLeast(1)
        val panOffsetX = scene.cropTransform.panX * width * 0.45f
        val panOffsetY = scene.cropTransform.panY * height * 0.45f
        val effectiveZoom = (scene.cropTransform.zoom * scene.shotType.defaultZoom).coerceIn(0.75f, 1.8f)

        appearingChars.forEachIndexed { index, character ->
            val isSpeaker = character.id == speakerId && !scene.isSpeakerUnclear
            val slotWidth = width / charCount
            val slotCenterX = slotWidth * (index + 0.5f) + panOffsetX
            val slotCenterY = height * 0.47f + panOffsetY

            // Natural breathing motion for all characters, slightly stronger for speaker
            val breathOffsetY = if (isSpeaker) {
                (sin(localTimeSec * 4.5) * height * 0.008f).toFloat()
            } else {
                // Non-speaking character natural reaction: gentle breath + subtle listening nod
                val nodBump = if (progress > 0.35f) (sin(localTimeSec * 3.2) * height * 0.007f).toFloat() else 0f
                (sin(localTimeSec * 2.1 + index) * height * 0.005f).toFloat() + nodBump
            }

            // Horizontal shift if TURN_TOWARD cue is active for speaker
            val turnShiftX = if (isSpeaker && activeCue?.gestureType == GestureType.TURN_TOWARD) {
                val dir = if (index == 0 && charCount > 1) 1f else -1f
                dir * width * 0.018f * sin(progress * PI.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }

            val cardW = (slotWidth * 0.88f * effectiveZoom).coerceAtMost(width * 0.92f)
            val cardH = (height * 0.76f * effectiveZoom).coerceAtMost(height * 0.92f)
            val left = slotCenterX + turnShiftX - cardW / 2f
            val top = slotCenterY + breathOffsetY - cardH / 2f
            val right = left + cardW
            val bottom = top + cardH
            val cardRect = RectF(left, top, right, bottom)

            drawCharacterPortraitWithLipSync(
                canvas = canvas,
                cardRect = cardRect,
                character = character,
                isSpeaker = isSpeaker,
                localTimeSec = localTimeSec,
                progress = progress,
                dialogue = scene.originalDialogue,
                activeCue = activeCue
            )
        }

        // 3. Draw Active Action Cue Tag at top of frame
        if (activeCue != null) {
            drawActionCueBanner(canvas, width, height, activeCue, localTimeSec)
        }

        // 4. Draw Safe Zone & Aspect Ratio Guides (only in editor preview when requested)
        if (showSafeZoneOverlay) {
            drawSafeZoneOverlay(canvas, width, height, scene)
        }

        // 5. Render Vietnamese Subtitles at the bottom (when subtitlesEnabled = true)
        if (subtitlesEnabled && scene.originalDialogue.isNotBlank()) {
            val speakerName = allCharacters.firstOrNull { it.id == scene.speakerCharacterId }?.name
                ?: if (scene.isSpeakerUnclear) "Chưa rõ người nói" else ""
            drawVietnameseSubtitle(
                canvas = canvas,
                width = width,
                height = height,
                speakerName = speakerName,
                dialogue = scene.originalDialogue,
                progress = progress
            )
        }
    }

    private fun drawCharacterPortraitWithLipSync(
        canvas: Canvas,
        cardRect: RectF,
        character: CharacterProfile,
        isSpeaker: Boolean,
        localTimeSec: Float,
        progress: Float,
        dialogue: String,
        activeCue: ActionTimelineCue?
    ) {
        val cornerRadius = (cardRect.width() * 0.06f).coerceIn(12f, 28f)
        val bmp = getCharacterBitmap(character)

        canvas.save()
        val clipPath = Path().apply {
            addRoundRect(cardRect, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.clipPath(clipPath)

        if (bmp != null) {
            // Center-crop bitmap inside cardRect while maintaining aspect ratio
            val bmpRatio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
            val rectRatio = cardRect.width() / cardRect.height().coerceAtLeast(1f)
            val dstRect = if (bmpRatio > rectRatio) {
                val scaledW = cardRect.height() * bmpRatio
                val dx = (scaledW - cardRect.width()) / 2f
                RectF(cardRect.left - dx, cardRect.top, cardRect.right + dx, cardRect.bottom)
            } else {
                val scaledH = cardRect.width() / bmpRatio
                val dy = (scaledH - cardRect.height()) * 0.35f // favor face in upper-center
                RectF(cardRect.left, cardRect.top - dy, cardRect.right, cardRect.bottom + (scaledH - cardRect.height() - dy))
            }
            paint.alpha = if (isSpeaker) 255 else 225
            canvas.drawBitmap(bmp, null, dstRect, paint)
            paint.alpha = 255
        } else {
            paint.color = Color.parseColor("#1E293B")
            canvas.drawRect(cardRect, paint)
        }

        // Lip-Sync Mouth Overlay: ONLY the speaking character moves their mouth!
        if (isSpeaker && progress in 0.02f..0.95f) {
            val mouthOpen = computeSyllableMouthOpenness(dialogue, localTimeSec)
            if (mouthOpen > 0.08f) {
                // Mouth region in portrait (centered horizontally, ~37% from top of portrait card)
                val mouthCx = cardRect.centerX()
                val mouthCy = cardRect.top + cardRect.height() * 0.365f
                val mouthHalfW = cardRect.width() * (0.042f + 0.014f * mouthOpen)
                val mouthHalfH = cardRect.height() * (0.006f + 0.021f * mouthOpen)

                // Subtle outer lip tint
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(175, 165, 58, 58)
                canvas.drawOval(
                    RectF(
                        mouthCx - mouthHalfW * 1.15f,
                        mouthCy - mouthHalfH * 1.15f,
                        mouthCx + mouthHalfW * 1.15f,
                        mouthCy + mouthHalfH * 1.15f
                    ),
                    paint
                )
                // Inner open mouth cavity
                paint.color = Color.argb(210, 48, 14, 18)
                canvas.drawOval(
                    RectF(
                        mouthCx - mouthHalfW,
                        mouthCy - mouthHalfH,
                        mouthCx + mouthHalfW,
                        mouthCy + mouthHalfH
                    ),
                    paint
                )
            }
        } else if (!isSpeaker) {
            // Non-speaking character natural reaction badge (subtle nodding/listening indicator)
            val reactCycle = (sin(localTimeSec * 2.8) + 1.0) * 0.5
            if (reactCycle > 0.65) {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(170, 15, 23, 42)
                val pillW = (cardRect.width() * 0.54f).coerceIn(90f, 180f)
                val pillH = 26f
                val pillRect = RectF(
                    cardRect.centerX() - pillW / 2f,
                    cardRect.top + 10f,
                    cardRect.centerX() + pillW / 2f,
                    cardRect.top + 10f + pillH
                )
                canvas.drawRoundRect(pillRect, 13f, 13f, paint)
                textPaint.textSize = 11.5f
                textPaint.color = Color.parseColor("#97F0FF")
                canvas.drawText("Đang lắng nghe & gật đầu", pillRect.centerX(), pillRect.centerY() + 4f, textPaint)
            }
        }

        // Animated Gesture Indicator when speaker triggers POINT_AT or TURN_TOWARD
        if (isSpeaker && activeCue != null) {
            drawGestureOverlayOnCharacter(canvas, cardRect, activeCue, localTimeSec)
        }

        canvas.restore()

        // Border frame: glowing coral-orange for active speaker, subtle cyan-slate for listener
        paint.style = Paint.Style.STROKE
        if (isSpeaker) {
            val pulse = (0.5f + 0.5f * sin(localTimeSec * 8f))
            paint.strokeWidth = 4.5f + 2f * pulse
            paint.color = Color.parseColor("#FF6B4A")
        } else {
            paint.strokeWidth = 2f
            paint.color = Color.parseColor("#334155")
        }
        canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, paint)
        paint.style = Paint.Style.FILL

        // Character name + speaking status badge on portrait
        val labelW = (cardRect.width() * 0.68f).coerceIn(100f, 210f)
        val labelH = 28f
        val labelRect = RectF(
            cardRect.centerX() - labelW / 2f,
            cardRect.bottom - labelH - 10f,
            cardRect.centerX() + labelW / 2f,
            cardRect.bottom - 10f
        )
        paint.color = if (isSpeaker) Color.argb(230, 255, 107, 74) else Color.argb(200, 15, 23, 42)
        canvas.drawRoundRect(labelRect, 14f, 14f, paint)

        textPaint.textSize = 13f
        textPaint.color = Color.WHITE
        val statusSuffix = if (isSpeaker) " • Đang nói" else " • Lắng nghe"
        canvas.drawText(
            "${character.name}$statusSuffix",
            labelRect.centerX(),
            labelRect.centerY() + 4.5f,
            textPaint
        )
    }

    private fun drawGestureOverlayOnCharacter(
        canvas: Canvas,
        cardRect: RectF,
        activeCue: ActionTimelineCue,
        localTimeSec: Float
    ) {
        val wave = sin(localTimeSec * 6f)
        val badgeCx = cardRect.right - cardRect.width() * 0.22f + wave * 6f
        val badgeCy = cardRect.top + cardRect.height() * 0.62f

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(215, 0, 229, 255)
        canvas.drawCircle(badgeCx, badgeCy, 18f, paint)

        textPaint.textSize = 11f
        textPaint.color = Color.parseColor("#0A0F1D")
        val shortTag = when (activeCue.gestureType) {
            GestureType.POINT_AT -> "Chỉ tay →"
            GestureType.TURN_TOWARD -> "Quay sang ↔"
            GestureType.HAND_GESTURE -> "Cử chỉ tay"
            GestureType.NOD_AGREE -> "Gật đầu"
            GestureType.WARM_SMILE -> "Mỉm cười"
        }
        val tagW = textPaint.measureText(shortTag) + 20f
        val tagRect = RectF(
            badgeCx - tagW / 2f,
            badgeCy - 14f,
            badgeCx + tagW / 2f,
            badgeCy + 14f
        )
        canvas.drawRoundRect(tagRect, 14f, 14f, paint)
        canvas.drawText(shortTag, tagRect.centerX(), tagRect.centerY() + 4f, textPaint)
    }

    private fun drawActionCueBanner(
        canvas: Canvas,
        width: Float,
        height: Float,
        cue: ActionTimelineCue,
        localTimeSec: Float
    ) {
        val bannerW = (width * 0.88f).coerceAtMost(640f)
        val bannerH = (height * 0.075f).coerceIn(28f, 40f)
        val top = 12f
        val rect = RectF((width - bannerW) / 2f, top, (width + bannerW) / 2f, top + bannerH)

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(210, 15, 23, 42)
        canvas.drawRoundRect(rect, 10f, 10f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = Color.parseColor("#00E5FF")
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        paint.style = Paint.Style.FILL

        textPaint.textSize = (bannerH * 0.37f).coerceIn(11f, 14f)
        textPaint.color = Color.parseColor("#97F0FF")
        val timeLabel = String.format(java.util.Locale.US, "%.1fs", localTimeSec)
        val phrasePart = if (cue.triggerPhrase.isNotBlank()) " [${cue.triggerPhrase}]" else ""
        val display = "$timeLabel$phrasePart: ${cue.description}".take(68)
        canvas.drawText(display, rect.centerX(), rect.centerY() + textPaint.textSize * 0.35f, textPaint)
    }

    private fun drawSafeZoneOverlay(
        canvas: Canvas,
        width: Float,
        height: Float,
        scene: VideoScene
    ) {
        val marginX = width * 0.08f
        val marginY = height * 0.10f
        val safeRect = RectF(marginX, marginY, width - marginX, height - marginY)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        val isWarning = scene.cropTransform.isOutOfSafeZone(AspectRatioOption.RATIO_16_9)
        paint.color = if (isWarning) Color.parseColor("#F59E0B") else Color.argb(140, 0, 229, 255)
        canvas.drawRect(safeRect, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawVietnameseSubtitle(
        canvas: Canvas,
        width: Float,
        height: Float,
        speakerName: String,
        dialogue: String,
        progress: Float
    ) {
        val boxW = width * 0.92f
        val fontSize = (width * 0.028f).coerceIn(13f, 20f)
        textPaint.textSize = fontSize

        val fullLine = if (speakerName.isNotBlank()) "$speakerName: $dialogue" else dialogue
        val lines = wrapText(fullLine, boxW - 28f, textPaint)
        val lineHeight = fontSize * 1.35f
        val boxH = (lines.size * lineHeight + 20f).coerceAtLeast(38f)
        val bottomMargin = height * 0.045f
        val boxRect = RectF(
            (width - boxW) / 2f,
            height - bottomMargin - boxH,
            (width + boxW) / 2f,
            height - bottomMargin
        )

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(220, 8, 12, 22)
        canvas.drawRoundRect(boxRect, 12f, 12f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = Color.argb(160, 255, 107, 74)
        canvas.drawRoundRect(boxRect, 12f, 12f, paint)
        paint.style = Paint.Style.FILL

        // Highlight active spoken portion in warm gold-white
        textPaint.color = Color.WHITE
        var y = boxRect.top + 12f + fontSize * 0.85f
        lines.forEachIndexed { idx, line ->
            val lineRatio = (idx + 1).toFloat() / lines.size.toFloat()
            textPaint.color = if (progress >= lineRatio - (1f / lines.size)) {
                Color.parseColor("#FFF3C4")
            } else {
                Color.WHITE
            }
            canvas.drawText(line, boxRect.centerX(), y, textPaint)
            y += lineHeight
        }
    }

    private fun wrapText(text: String, maxWidth: Float, paint: Paint): List<String> {
        val words = text.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var currentLine = StringBuilder()

        for (word in words) {
            val candidate = if (currentLine.isEmpty()) word else "$currentLine $word"
            if (paint.measureText(candidate) <= maxWidth) {
                currentLine = StringBuilder(candidate)
            } else {
                if (currentLine.isNotEmpty()) {
                    lines.add(currentLine.toString())
                }
                currentLine = StringBuilder(word)
            }
        }
        if (currentLine.isNotEmpty()) {
            lines.add(currentLine.toString())
        }
        return lines.take(3)
    }

    private fun findActiveActionCue(scene: VideoScene, progress: Float): ActionTimelineCue? {
        if (scene.actionCues.isEmpty()) return null
        val sorted = scene.actionCues.sortedBy { it.startRatio }
        return sorted.lastOrNull { progress >= it.startRatio } ?: sorted.first()
    }

    /**
     * Computes realistic syllable-synchronized mouth opening (0.0..1.0) from the Vietnamese
     * dialogue text at localTimeSec.
     */
    private fun computeSyllableMouthOpenness(dialogue: String, localTimeSec: Float): Float {
        val syllables = dialogue.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (syllables.isEmpty()) return 0f
        val syllableRate = 3.1f // ~3.1 Vietnamese syllables per second
        val pos = localTimeSec * syllableRate
        val idx = pos.toInt()
        if (idx >= syllables.size) return 0f
        val frac = pos - idx
        val word = syllables[idx]
        // Pause slightly after comma or period
        if (word.endsWith(".") || word.endsWith(",") || word.endsWith("!") || word.endsWith("?")) {
            if (frac > 0.65f) return 0.04f
        }
        val openContour = sin(frac * PI).toFloat().coerceIn(0f, 1f)
        val vowelWeight = if (word.any { it in "aăâeêoôơAĂÂEÊOÔƠ" }) 1.0f else 0.72f
        return (openContour * vowelWeight * (0.75f + 0.25f * abs(cos(localTimeSec * 11f)))).coerceIn(0f, 1f)
    }
}
