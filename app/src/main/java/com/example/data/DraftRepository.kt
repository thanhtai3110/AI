package com.example.data

import android.content.Context
import android.util.Log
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
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "DraftRepository"
private const val PREFS_NAME = "anh_thanh_video_ai_draft_prefs"
private const val KEY_DRAFT_JSON = "project_draft_v1"

class DraftRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadOrInitSampleDraft(): ProjectDraft {
        val raw = prefs.getString(KEY_DRAFT_JSON, null)
        if (raw.isNullOrBlank()) {
            val sample = SampleProjectFactory.createSampleDraft()
            saveDraft(sample)
            return sample
        }
        return try {
            deserializeDraft(JSONObject(raw))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse saved draft, restoring sample draft", e)
            SampleProjectFactory.createSampleDraft()
        }
    }

    fun saveDraft(draft: ProjectDraft) {
        try {
            val json = serializeDraft(draft)
            prefs.edit().putString(KEY_DRAFT_JSON, json.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save draft", e)
        }
    }

    private fun serializeDraft(draft: ProjectDraft): JSONObject {
        val root = JSONObject()
        root.put("projectName", draft.projectName)
        root.put("aspectRatio", draft.aspectRatio.label)
        root.put("rawScript", draft.rawScript)
        root.put("subtitlesEnabled", draft.subtitlesEnabled)
        root.put("motionServiceMode", draft.motionServiceMode.name)
        root.put("lastSavedTimestampMillis", draft.lastSavedTimestampMillis)

        val charsArr = JSONArray()
        draft.characters.forEach { ch ->
            val obj = JSONObject()
            obj.put("id", ch.id)
            obj.put("name", ch.name)
            obj.put("imageUriString", ch.imageUriString ?: "")
            obj.put("drawableResId", ch.drawableResId ?: 0)
            obj.put("voicePreset", ch.voicePreset.id)
            obj.put("appearanceTraits", ch.appearanceTraits)
            charsArr.put(obj)
        }
        root.put("characters", charsArr)

        val scenesArr = JSONArray()
        draft.scenes.forEach { sc ->
            val obj = JSONObject()
            obj.put("id", sc.id)
            obj.put("orderIndex", sc.orderIndex)
            val appIds = JSONArray()
            sc.appearingCharacterIds.forEach { appIds.put(it) }
            obj.put("appearingCharacterIds", appIds)
            obj.put("speakerCharacterId", sc.speakerCharacterId ?: "")
            obj.put("isSpeakerUnclear", sc.isSpeakerUnclear)
            obj.put("originalDialogue", sc.originalDialogue)
            obj.put("actionSummary", sc.actionSummary)
            obj.put("durationSec", sc.durationSec.toDouble())
            obj.put("shotType", sc.shotType.name)
            obj.put("panX", sc.cropTransform.panX.toDouble())
            obj.put("panY", sc.cropTransform.panY.toDouble())
            obj.put("zoom", sc.cropTransform.zoom.toDouble())
            obj.put("renderStatus", sc.renderStatus.name)
            obj.put("generatedAudioPath", sc.generatedAudioPath ?: "")
            obj.put("isDuplicateFlagged", sc.isDuplicateFlagged)
            obj.put("duplicateReason", sc.duplicateReason ?: "")
            obj.put("keepIntentionalDuplicate", sc.keepIntentionalDuplicate)
            obj.put("renderRevision", sc.renderRevision)

            val cuesArr = JSONArray()
            sc.actionCues.forEach { cue ->
                val cObj = JSONObject()
                cObj.put("id", cue.id)
                cObj.put("triggerPhrase", cue.triggerPhrase)
                cObj.put("startRatio", cue.startRatio.toDouble())
                cObj.put("description", cue.description)
                cObj.put("gestureType", cue.gestureType.name)
                cObj.put("targetCharacterName", cue.targetCharacterName)
                cuesArr.put(cObj)
            }
            obj.put("actionCues", cuesArr)
            scenesArr.put(obj)
        }
        root.put("scenes", scenesArr)
        return root
    }

    private fun deserializeDraft(root: JSONObject): ProjectDraft {
        val sampleCharsById = SampleProjectFactory.createSampleCharacters().associateBy { it.id }
        val charsArr = root.optJSONArray("characters") ?: JSONArray()
        val characters = mutableListOf<CharacterProfile>()
        for (i in 0 until charsArr.length()) {
            val obj = charsArr.getJSONObject(i)
            val id = obj.getString("id")
            val uriStr = obj.optString("imageUriString", "").takeIf { it.isNotBlank() }
            val savedResId = obj.optInt("drawableResId", 0).takeIf { it != 0 }
                ?: sampleCharsById[id]?.drawableResId
            characters.add(
                CharacterProfile(
                    id = id,
                    name = obj.optString("name", "Nhân vật"),
                    imageUriString = uriStr,
                    drawableResId = savedResId,
                    voicePreset = VoicePreset.fromId(obj.optString("voicePreset")),
                    appearanceTraits = obj.optString("appearanceTraits", "Giữ khuôn mặt, kiểu tóc và trang phục gốc")
                )
            )
        }

        val scenesArr = root.optJSONArray("scenes") ?: JSONArray()
        val scenes = mutableListOf<VideoScene>()
        for (i in 0 until scenesArr.length()) {
            val obj = scenesArr.getJSONObject(i)
            val appArr = obj.optJSONArray("appearingCharacterIds") ?: JSONArray()
            val appearingIds = (0 until appArr.length()).map { appArr.getString(it) }
            val cuesArr = obj.optJSONArray("actionCues") ?: JSONArray()
            val cues = (0 until cuesArr.length()).map { idx ->
                val cObj = cuesArr.getJSONObject(idx)
                ActionTimelineCue(
                    id = cObj.optString("id", "cue_$idx"),
                    triggerPhrase = cObj.optString("triggerPhrase", ""),
                    startRatio = cObj.optDouble("startRatio", 0.0).toFloat(),
                    description = cObj.optString("description", ""),
                    gestureType = GestureType.fromNameOrDefault(cObj.optString("gestureType")),
                    targetCharacterName = cObj.optString("targetCharacterName", "")
                )
            }
            val speakerId = obj.optString("speakerCharacterId", "").takeIf { it.isNotBlank() }
            val statusName = obj.optString("renderStatus", SceneRenderStatus.READY.name)
            val status = SceneRenderStatus.entries.firstOrNull { it.name == statusName }
                ?: SceneRenderStatus.READY
            scenes.add(
                VideoScene(
                    id = obj.optString("id", "scene_$i"),
                    orderIndex = obj.optInt("orderIndex", i),
                    appearingCharacterIds = appearingIds,
                    speakerCharacterId = speakerId,
                    isSpeakerUnclear = obj.optBoolean("isSpeakerUnclear", speakerId == null),
                    originalDialogue = obj.optString("originalDialogue", ""),
                    actionSummary = obj.optString("actionSummary", ""),
                    actionCues = cues,
                    durationSec = obj.optDouble("durationSec", 4.5).toFloat(),
                    shotType = ShotType.fromNameOrDefault(obj.optString("shotType")),
                    cropTransform = CropTransform(
                        panX = obj.optDouble("panX", 0.0).toFloat(),
                        panY = obj.optDouble("panY", 0.0).toFloat(),
                        zoom = obj.optDouble("zoom", 1.0).toFloat()
                    ),
                    renderStatus = if (status == SceneRenderStatus.GENERATING) SceneRenderStatus.READY else status,
                    generatedAudioPath = obj.optString("generatedAudioPath", "").takeIf { it.isNotBlank() },
                    isDuplicateFlagged = obj.optBoolean("isDuplicateFlagged", false),
                    duplicateReason = obj.optString("duplicateReason", "").takeIf { it.isNotBlank() },
                    keepIntentionalDuplicate = obj.optBoolean("keepIntentionalDuplicate", false),
                    renderRevision = obj.optInt("renderRevision", 0)
                )
            )
        }

        val modeName = root.optString("motionServiceMode", MotionServiceMode.CLOUD_AI_MOTION_SYNC.name)
        val mode = MotionServiceMode.entries.firstOrNull { it.name == modeName }
            ?: MotionServiceMode.CLOUD_AI_MOTION_SYNC

        return ProjectDraft(
            projectName = root.optString("projectName", "Dự án Ảnh thành Video AI"),
            aspectRatio = AspectRatioOption.fromLabel(root.optString("aspectRatio", "16:9")),
            rawScript = root.optString("rawScript", SampleProjectFactory.SAMPLE_SCRIPT),
            characters = characters.ifEmpty { SampleProjectFactory.createSampleCharacters() },
            scenes = scenes.ifEmpty { SampleProjectFactory.createSampleScenes() },
            subtitlesEnabled = root.optBoolean("subtitlesEnabled", true),
            motionServiceMode = mode,
            lastSavedTimestampMillis = root.optLong("lastSavedTimestampMillis", System.currentTimeMillis())
        )
    }
}
