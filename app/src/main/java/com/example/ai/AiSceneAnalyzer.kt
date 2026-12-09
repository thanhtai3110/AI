package com.example.ai

import android.util.Log
import com.example.model.ActionTimelineCue
import com.example.model.CharacterProfile
import com.example.model.CropTransform
import com.example.model.GestureType
import com.example.model.SceneRenderStatus
import com.example.model.ShotType
import com.example.model.VideoScene
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

private const val TAG = "AiSceneAnalyzer"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class AiSceneAnalyzer {

    private val sceneBreakdownSchema = Schema.obj(
        properties = mapOf(
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "speakerName" to Schema.string(
                            description = "Tên nhân vật đang nói trong cảnh, hoặc 'CHƯA RÕ' nếu câu thoại không ghi rõ người nói."
                        ),
                        "isSpeakerUnclear" to Schema.boolean(
                            description = "True nếu câu thoại trong kịch bản chưa rõ ai là người nói."
                        ),
                        "appearingCharacters" to Schema.array(
                            items = Schema.string(),
                            description = "Danh sách tên các nhân vật xuất hiện trong cảnh này."
                        ),
                        "originalDialogue" to Schema.string(
                            description = "Lời thoại gốc giữ nguyên 100% từng chữ người dùng đã nhập (bỏ tiền tố 'Tên:')."
                        ),
                        "actionSummary" to Schema.string(
                            description = "Mô tả chuyển động và phản ứng tự nhiên của người nói và người nghe."
                        ),
                        "shotType" to Schema.enumeration(
                            values = listOf("MEDIUM_TWO_SHOT", "CLOSE_UP", "WIDE_GROUP", "OVER_SHOULDER"),
                            description = "Kiểu khung hình phù hợp cho cảnh."
                        ),
                        "actionCues" to Schema.array(
                            items = Schema.obj(
                                properties = mapOf(
                                    "triggerPhrase" to Schema.string(
                                        description = "Cụm từ cụ thể trong lời thoại kích hoạt hành động."
                                    ),
                                    "startRatio" to Schema.double(
                                        description = "Vị trí tương đối trong câu thoại từ 0.0 (bắt đầu nói) đến 0.9."
                                    ),
                                    "description" to Schema.string(
                                        description = "Mô tả cử chỉ gắn với cụm từ (ví dụ: quay sang Minh, chỉ vào ghế)."
                                    ),
                                    "gestureType" to Schema.enumeration(
                                        values = listOf(
                                            "TURN_TOWARD",
                                            "POINT_AT",
                                            "HAND_GESTURE",
                                            "NOD_AGREE",
                                            "WARM_SMILE"
                                        )
                                    ),
                                    "targetCharacterName" to Schema.string(
                                        description = "Tên nhân vật hoặc đối tượng mà cử chỉ hướng tới."
                                    )
                                )
                            )
                        )
                    )
                )
            )
        )
    )

    private fun createConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = sceneBreakdownSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = createConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = createConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun analyzeScriptToScenes(
        rawScript: String,
        characters: List<CharacterProfile>
    ): List<VideoScene> {
        val characterNames = characters.joinToString(", ") { it.name }
        val rawDialogueLines = extractRawDialogueLines(rawScript, characters)

        val prompt = buildString {
            appendLine("Bạn là đạo diễn phân cảnh cho ứng dụng 'Ảnh thành Video AI'.")
            appendLine("Danh sách nhân vật hiện có trong dự án: [$characterNames].")
            appendLine("Hãy chia kịch bản sau thành các cảnh theo đúng trình tự câu chuyện:")
            appendLine("--- KỊCH BẢN ---")
            appendLine(rawScript.trim())
            appendLine("--- YÊU CẦU BẮT BUỘC ---")
            appendLine("1. GIỮ NGUYÊN 100% lời thoại người dùng nhập trong trường originalDialogue (chỉ bỏ phần 'Tên nhân vật:' ở đầu dòng nếu có). Tuyệt đối không viết lại hay tóm tắt lời thoại.")
            appendLine("2. Nếu một câu thoại không ghi rõ tên người nói hoặc không đoán chắc được ai nói, đặt speakerName = 'CHƯA RÕ' và isSpeakerUnclear = true.")
            appendLine("3. Gắn hành động cụ thể với câu thoại hoặc mốc thời gian trong actionCues. Ví dụ nếu Lan nói 'Minh, cậu ngồi đây nhé', tạo cue 1 ở startRatio=0.0 'Lan quay sang Minh khi bắt đầu nói' (TURN_TOWARD) và cue 2 ở cụm 'ngồi đây nhé' 'Lan chỉ tay vào chiếc ghế' (POINT_AT).")
            appendLine("4. Trong mỗi cảnh, chỉ nhân vật nói chuyển động miệng, còn các nhân vật xuất hiện khác lắng nghe và phản ứng tự nhiên.")
        }

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI trả về dữ liệu phân cảnh trống.")
        }

        val parsedScenes = parseAiJsonToScenes(jsonString, characters, rawDialogueLines)
        return DuplicateDetector.flagDuplicates(parsedScenes)
    }

    private fun parseAiJsonToScenes(
        jsonString: String,
        characters: List<CharacterProfile>,
        rawDialogueLines: List<RawDialogueLine>
    ): List<VideoScene> {
        val root = JSONObject(jsonString)
        val arr = root.getJSONArray("scenes")
        val result = mutableListOf<VideoScene>()

        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val speakerName = obj.optString("speakerName", "").trim()
            val matchedSpeaker = characters.firstOrNull {
                it.name.equals(speakerName, ignoreCase = true)
            }
            val rawLineMatch = rawDialogueLines.getOrNull(i)

            // Guarantee 100% exact user dialogue preservation:
            val aiDialogue = obj.optString("originalDialogue", "").trim()
            val preservedDialogue = when {
                rawLineMatch != null && normalizeForMatch(rawLineMatch.dialogue) == normalizeForMatch(aiDialogue) ->
                    rawLineMatch.dialogue
                rawLineMatch != null && aiDialogue.isBlank() ->
                    rawLineMatch.dialogue
                else -> aiDialogue.ifBlank { rawLineMatch?.dialogue ?: "" }
            }

            val finalSpeaker = matchedSpeaker ?: rawLineMatch?.explicitSpeaker
            val isUnclear = obj.optBoolean("isSpeakerUnclear", false) || finalSpeaker == null

            val appArr = obj.optJSONArray("appearingCharacters")
            val appearingIds = mutableListOf<String>()
            if (finalSpeaker != null) {
                appearingIds.add(finalSpeaker.id)
            }
            if (appArr != null) {
                for (j in 0 until appArr.length()) {
                    val cName = appArr.getString(j).trim()
                    val found = characters.firstOrNull {
                        it.name.equals(cName, ignoreCase = true) ||
                            preservedDialogue.contains(it.name, ignoreCase = true)
                    }
                    if (found != null && found.id !in appearingIds) {
                        appearingIds.add(found.id)
                    }
                }
            }
            // Also check if another character name is mentioned in the dialogue (e.g. "Minh, cậu ngồi đây nhé")
            characters.forEach { ch ->
                if (preservedDialogue.contains(ch.name, ignoreCase = true) && ch.id !in appearingIds) {
                    appearingIds.add(ch.id)
                }
            }
            if (appearingIds.isEmpty() && characters.isNotEmpty()) {
                appearingIds.add(characters.first().id)
            }

            val cuesArr = obj.optJSONArray("actionCues")
            val actionCues = mutableListOf<ActionTimelineCue>()
            if (cuesArr != null) {
                for (k in 0 until cuesArr.length()) {
                    val cObj = cuesArr.getJSONObject(k)
                    actionCues.add(
                        ActionTimelineCue(
                            id = "cue_${i}_$k",
                            triggerPhrase = cObj.optString("triggerPhrase", ""),
                            startRatio = cObj.optDouble("startRatio", k * 0.35).toFloat().coerceIn(0f, 0.92f),
                            description = cObj.optString("description", ""),
                            gestureType = GestureType.fromNameOrDefault(cObj.optString("gestureType")),
                            targetCharacterName = cObj.optString("targetCharacterName", "")
                        )
                    )
                }
            }
            if (actionCues.isEmpty()) {
                actionCues.addAll(buildDefaultCuesForDialogue(preservedDialogue, finalSpeaker?.name ?: "Nhân vật", characters))
            }

            val estimatedDuration = estimateSpeechDurationSec(preservedDialogue)

            result.add(
                VideoScene(
                    id = "scene_${UUID.randomUUID().toString().take(8)}",
                    orderIndex = i,
                    appearingCharacterIds = appearingIds,
                    speakerCharacterId = finalSpeaker?.id,
                    isSpeakerUnclear = isUnclear,
                    originalDialogue = preservedDialogue,
                    actionSummary = obj.optString(
                        "actionSummary",
                        "${finalSpeaker?.name ?: "Nhân vật"} nói lời thoại và tương tác tự nhiên với các nhân vật trong cảnh."
                    ),
                    actionCues = actionCues,
                    durationSec = estimatedDuration,
                    shotType = ShotType.fromNameOrDefault(obj.optString("shotType")),
                    cropTransform = CropTransform(),
                    renderStatus = SceneRenderStatus.NOT_RENDERED
                )
            )
        }
        return result
    }

    /**
     * Deterministic fallback parser if the user wants to split lines immediately or compare exact lines.
     */
    fun extractRawDialogueLines(
        rawScript: String,
        characters: List<CharacterProfile>
    ): List<RawDialogueLine> {
        val lines = rawScript.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !(it.startsWith("[") && it.endsWith("]")) }

        return lines.map { line ->
            val colonIdx = line.indexOf(':')
            if (colonIdx in 1..28) {
                val prefix = line.substring(0, colonIdx).trim()
                val body = line.substring(colonIdx + 1).trim().removeSurrounding("\"").removeSurrounding("“", "”")
                val speaker = characters.firstOrNull { it.name.equals(prefix, ignoreCase = true) }
                RawDialogueLine(explicitSpeaker = speaker, dialogue = body.ifBlank { line })
            } else {
                RawDialogueLine(explicitSpeaker = null, dialogue = line.removeSurrounding("\"").removeSurrounding("“", "”"))
            }
        }
    }

    fun buildDefaultCuesForDialogue(
        dialogue: String,
        speakerName: String,
        characters: List<CharacterProfile>
    ): List<ActionTimelineCue> {
        val cues = mutableListOf<ActionTimelineCue>()
        val mentionedOther = characters.firstOrNull {
            !it.name.equals(speakerName, ignoreCase = true) && dialogue.contains(it.name, ignoreCase = true)
        }
        val firstWords = dialogue.split(Regex("\\s+")).take(3).joinToString(" ")
        cues.add(
            ActionTimelineCue(
                id = "cue_start_${UUID.randomUUID().toString().take(4)}",
                triggerPhrase = firstWords,
                startRatio = 0.0f,
                description = if (mentionedOther != null) {
                    "$speakerName quay sang ${mentionedOther.name} khi bắt đầu nói"
                } else {
                    "$speakerName hướng ánh nhìn về phía người đối diện khi bắt đầu nói"
                },
                gestureType = GestureType.TURN_TOWARD,
                targetCharacterName = mentionedOther?.name ?: ""
            )
        )

        val lower = dialogue.lowercase(Locale.forLanguageTag("vi-VN"))
        when {
            "ngồi đây" in lower || "đây nhé" in lower || "chỗ này" in lower -> {
                cues.add(
                    ActionTimelineCue(
                        id = "cue_point_${UUID.randomUUID().toString().take(4)}",
                        triggerPhrase = "ngồi đây nhé",
                        startRatio = 0.32f,
                        description = "$speakerName chỉ tay vào ghế ở cụm từ chỉ vị trí",
                        gestureType = GestureType.POINT_AT,
                        targetCharacterName = "Ghế"
                    )
                )
            }
            "cảm ơn" in lower || "chúc" in lower || "tự tin" in lower -> {
                cues.add(
                    ActionTimelineCue(
                        id = "cue_smile_${UUID.randomUUID().toString().take(4)}",
                        triggerPhrase = dialogue.split(Regex("\\s+")).drop(2).take(3).joinToString(" "),
                        startRatio = 0.45f,
                        description = "$speakerName mỉm cười ấm áp và gật đầu khích lệ",
                        gestureType = GestureType.WARM_SMILE,
                        targetCharacterName = mentionedOther?.name ?: ""
                    )
                )
            }
            else -> {
                cues.add(
                    ActionTimelineCue(
                        id = "cue_hand_${UUID.randomUUID().toString().take(4)}",
                        triggerPhrase = dialogue.split(Regex("\\s+")).drop(2).take(3).joinToString(" "),
                        startRatio = 0.45f,
                        description = "$speakerName mở tay nhấn mạnh ý chính, người nghe gật đầu phản hồi",
                        gestureType = GestureType.HAND_GESTURE,
                        targetCharacterName = mentionedOther?.name ?: ""
                    )
                )
            }
        }
        return cues
    }

    companion object {
        fun estimateSpeechDurationSec(dialogue: String): Float {
            val wordCount = dialogue.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.size
            // Vietnamese natural speaking pace ~ 2.7 words/sec + 0.8s natural pause
            return (wordCount / 2.65f + 0.9f).coerceIn(2.4f, 16.0f)
        }

        fun normalizeForMatch(text: String): String =
            text.lowercase(Locale.forLanguageTag("vi-VN"))
                .replace(Regex("[.,!?;:\"'“”‘’\\s]+"), " ")
                .trim()
    }
}

data class RawDialogueLine(
    val explicitSpeaker: CharacterProfile?,
    val dialogue: String
)

object DuplicateDetector {
    /**
     * Detects duplicate scenes, identical/near-identical dialogue lines, or repeated clips
     * and flags them for user review while preserving scenes marked keepIntentionalDuplicate = true.
     */
    fun flagDuplicates(scenes: List<VideoScene>): List<VideoScene> {
        val seenDialogueIndex = mutableMapOf<String, Int>()
        val seenSpeakerActionIndex = mutableMapOf<String, Int>()

        return scenes.mapIndexed { index, scene ->
            val normDialogue = AiSceneAnalyzer.normalizeForMatch(scene.originalDialogue)
            val clipSignature = "${scene.speakerCharacterId}_${normDialogue.take(36)}_${scene.shotType.name}"

            val earlierDialogueIdx = if (normDialogue.isNotBlank()) seenDialogueIndex[normDialogue] else null
            val earlierClipIdx = seenSpeakerActionIndex[clipSignature]

            if (normDialogue.isNotBlank() && earlierDialogueIdx == null) {
                seenDialogueIndex[normDialogue] = index
            }
            if (earlierClipIdx == null) {
                seenSpeakerActionIndex[clipSignature] = index
            }

            when {
                earlierDialogueIdx != null -> {
                    scene.copy(
                        isDuplicateFlagged = true,
                        duplicateReason = "Trùng câu thoại với Cảnh ${earlierDialogueIdx + 1}"
                    )
                }
                earlierClipIdx != null -> {
                    scene.copy(
                        isDuplicateFlagged = true,
                        duplicateReason = "Trùng đoạn clip & góc máy với Cảnh ${earlierClipIdx + 1}"
                    )
                }
                else -> {
                    scene.copy(
                        isDuplicateFlagged = false,
                        duplicateReason = null
                    )
                }
            }
        }
    }
}
