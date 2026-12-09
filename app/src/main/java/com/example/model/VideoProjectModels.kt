package com.example.model

import com.example.R

enum class AspectRatioOption(
    val label: String,
    val subtitle: String,
    val ratioValue: Float,
    val widthPx: Int,
    val heightPx: Int
) {
    RATIO_16_9("16:9", "Ngang (YouTube / TV)", 16f / 9f, 854, 480),
    RATIO_9_16("9:16", "Dọc (Shorts / Reels / TikTok)", 9f / 16f, 480, 854),
    RATIO_1_1("1:1", "Vuông (Facebook / Bài đăng)", 1f, 640, 640);

    companion object {
        fun fromLabel(label: String): AspectRatioOption =
            entries.firstOrNull { it.label == label } ?: RATIO_16_9
    }
}

enum class VoicePreset(
    val id: String,
    val displayName: String,
    val pitch: Float,
    val speechRate: Float,
    val baseFreqHz: Float
) {
    VI_MALE_YOUNG("vi_male_young", "Nam trẻ miền Bắc (Minh)", 1.02f, 1.02f, 135f),
    VI_FEMALE_YOUNG("vi_female_young", "Nữ trẻ truyền cảm (Lan)", 1.24f, 1.04f, 225f),
    VI_MALE_WARM("vi_male_warm", "Nam trầm ấm (Thầy An)", 0.85f, 0.94f, 110f),
    VI_FEMALE_GENTLE("vi_female_gentle", "Nữ hiền hậu (Mẹ Minh)", 1.08f, 0.95f, 190f);

    companion object {
        fun fromId(id: String): VoicePreset =
            entries.firstOrNull { it.id == id } ?: VI_MALE_YOUNG
    }
}

enum class ShotType(val displayName: String, val defaultZoom: Float) {
    MEDIUM_TWO_SHOT("Trung cảnh 2 người", 1.0f),
    CLOSE_UP("Cận cảnh biểu cảm", 1.16f),
    WIDE_GROUP("Toàn cảnh nhóm", 0.95f),
    OVER_SHOULDER("Góc nhìn đối thoại", 1.05f);

    companion object {
        fun fromNameOrDefault(name: String): ShotType =
            entries.firstOrNull { it.name == name || it.displayName.equals(name, ignoreCase = true) }
                ?: MEDIUM_TWO_SHOT
    }
}

enum class GestureType(val vietnameseName: String) {
    TURN_TOWARD("Quay sang người đối diện"),
    POINT_AT("Chỉ tay về phía ghế / vật thể"),
    HAND_GESTURE("Mở tay trò chuyện tự nhiên"),
    NOD_AGREE("Gật đầu đồng tình"),
    WARM_SMILE("Mỉm cười phản hồi");

    companion object {
        fun fromNameOrDefault(name: String): GestureType =
            entries.firstOrNull { it.name == name } ?: HAND_GESTURE
    }
}

data class ActionTimelineCue(
    val id: String,
    val triggerPhrase: String,
    val startRatio: Float, // 0.0f..1.0f relative to dialogue duration
    val description: String,
    val gestureType: GestureType,
    val targetCharacterName: String = ""
)

data class CropTransform(
    val panX: Float = 0f, // -0.45f .. +0.45f normalized
    val panY: Float = 0f, // -0.45f .. +0.45f normalized
    val zoom: Float = 1.0f // 0.85f .. 1.6f
) {
    /**
     * Checks if the character's face (around y = -0.18) or gesturing hands (around y = +0.28)
     * risk being clipped when the target aspect ratio crops vertically (e.g., 16:9) or horizontally (9:16).
     */
    fun isOutOfSafeZone(aspectRatio: AspectRatioOption): Boolean {
        val verticalTightness = if (aspectRatio == AspectRatioOption.RATIO_16_9) 1.35f else 1.0f
        val horizontalTightness = if (aspectRatio == AspectRatioOption.RATIO_9_16) 1.35f else 1.0f
        val effectivePanY = kotlin.math.abs(panY) * verticalTightness * zoom
        val effectivePanX = kotlin.math.abs(panX) * horizontalTightness * zoom
        return effectivePanY > 0.24f || effectivePanX > 0.26f || (aspectRatio == AspectRatioOption.RATIO_16_9 && zoom > 1.22f)
    }

    fun safeZoneHint(aspectRatio: AspectRatioOption): String {
        if (!isOutOfSafeZone(aspectRatio)) {
            return "Khuôn mặt & cử chỉ tay nằm trong vùng an toàn (${aspectRatio.label})"
        }
        return when (aspectRatio) {
            AspectRatioOption.RATIO_16_9 ->
                "Cảnh báo 16:9: Mặt hoặc bàn tay gần rìa trên/dưới. Hãy kéo khung hoặc giảm phóng đại để giữ trọn mặt và tay."
            AspectRatioOption.RATIO_9_16 ->
                "Cảnh báo 9:16: Nhân vật lệch rìa trái/phải. Hãy kéo ảnh về giữa vùng an toàn."
            AspectRatioOption.RATIO_1_1 ->
                "Cảnh báo 1:1: Vùng cắt đang lệch khỏi trung tâm khuôn mặt/cử chỉ."
        }
    }
}

enum class SceneRenderStatus(val label: String) {
    NOT_RENDERED("Chưa tạo clip"),
    GENERATING("Đang đồng bộ giọng & khẩu hình..."),
    READY("Đã đồng bộ khẩu hình & âm thanh"),
    FAILED("Tạo thất bại - Bấm thử lại")
}

data class CharacterProfile(
    val id: String,
    val name: String,
    val imageUriString: String?, // Custom uploaded URI (JPG/PNG/WebP)
    val drawableResId: Int?,     // Bundled sample drawable
    val voicePreset: VoicePreset,
    val appearanceTraits: String // Keeps face, hair, and outfit consistent across scenes
)

data class VideoScene(
    val id: String,
    val orderIndex: Int,
    val appearingCharacterIds: List<String>,
    val speakerCharacterId: String?, // null if unclear who speaks
    val isSpeakerUnclear: Boolean,
    val originalDialogue: String,    // Strictly preserved from user input
    val actionSummary: String,
    val actionCues: List<ActionTimelineCue>,
    val durationSec: Float,          // Derived from actual synthesized Vietnamese audio duration
    val shotType: ShotType,
    val cropTransform: CropTransform = CropTransform(),
    val renderStatus: SceneRenderStatus = SceneRenderStatus.NOT_RENDERED,
    val renderErrorMessage: String? = null,
    val generatedAudioPath: String? = null,
    val isDuplicateFlagged: Boolean = false,
    val duplicateReason: String? = null,
    val keepIntentionalDuplicate: Boolean = false,
    val renderRevision: Int = 0
)

enum class MotionServiceMode(val title: String, val badgeText: String, val description: String) {
    SMART_SLIDESHOW_25D(
        title = "Chế độ Trình chiếu chuyển động 2.5D & Khẩu hình nội suy",
        badgeText = "Chế độ Trình chiếu + Khẩu hình 2.5D (Sẵn sàng xuất MP4)",
        description = "Chưa kết nối máy chủ render video AI bên ngoài. Hệ thống dùng ảnh tham chiếu nhân vật, tạo giọng nói tiếng Việt, nội suy cử động miệng khi nói, cử chỉ chỉ tay/quay đầu và xuất MP4 trực tiếp."
    ),
    CLOUD_AI_MOTION_SYNC(
        title = "Chế độ Đồng bộ AI Đám mây (Firebase AI Logic + Lip-Sync)",
        badgeText = "AI Đám mây: Giữ nhân dạng + Đồng bộ khẩu hình",
        description = "Kết hợp phân tích kịch bản & cử chỉ theo mốc thời gian bằng Gemini trên máy chủ với bộ tạo khẩu hình tiếng Việt theo biên độ âm thanh thực tế."
    )
}

data class ProjectDraft(
    val projectName: String,
    val aspectRatio: AspectRatioOption,
    val rawScript: String,
    val characters: List<CharacterProfile>,
    val scenes: List<VideoScene>,
    val subtitlesEnabled: Boolean,
    val motionServiceMode: MotionServiceMode,
    val lastSavedTimestampMillis: Long
)

object SampleProjectFactory {
    const val SAMPLE_SCRIPT = """[Bối cảnh: Phòng học đại học buổi sáng]
Lan: Minh, cậu ngồi đây nhé. Hôm nay nhóm mình thuyết trình đề tài văn hóa Việt Nam đấy.
Minh: Cảm ơn Lan nhé! Mình đã chuẩn bị xong phần hình ảnh minh họa cho cả nhóm rồi.
Thầy An: Chào các em, thầy rất mong chờ phần trình bày sáng tạo của nhóm Minh và Lan hôm nay.
Mẹ Minh: Tối qua ở nhà Minh đã luyện tập rất kỹ, chúc các con thuyết trình thật tự tin nhé!"""

    fun createSampleCharacters(): List<CharacterProfile> = listOf(
        CharacterProfile(
            id = "char_minh",
            name = "Minh",
            imageUriString = null,
            drawableResId = R.drawable.img_char_minh_1796804492531,
            voicePreset = VoicePreset.VI_MALE_YOUNG,
            appearanceTraits = "Khuôn mặt nam sinh trẻ trung, tóc đen gọn, áo sơ mi xanh nhạt khoác ngoài áo thun trắng, đeo quai balo"
        ),
        CharacterProfile(
            id = "char_lan",
            name = "Lan",
            imageUriString = null,
            drawableResId = R.drawable.img_char_lan_1796804487779,
            voicePreset = VoicePreset.VI_FEMALE_YOUNG,
            appearanceTraits = "Khuôn mặt nữ sinh tươi tắn, tóc đen dài ngang vai uốn nhẹ, áo cardigan len vàng nhạt ngoài sơ mi trắng, đeo thẻ sinh viên"
        ),
        CharacterProfile(
            id = "char_thay_an",
            name = "Thầy An",
            imageUriString = null,
            drawableResId = R.drawable.img_char_thay_an_1796804494435,
            voicePreset = VoicePreset.VI_MALE_WARM,
            appearanceTraits = "Thầy giáo 45 tuổi điềm đạm, đeo kính gọng mảnh, áo sơ mi màu kem và cà vạt tối màu, tay cầm sổ bài giảng"
        ),
        CharacterProfile(
            id = "char_me_minh",
            name = "Mẹ Minh",
            imageUriString = null,
            drawableResId = R.drawable.img_char_me_minh_1796804495832,
            voicePreset = VoicePreset.VI_FEMALE_GENTLE,
            appearanceTraits = "Người mẹ Việt Nam hiền hậu, tóc búi gọn gàng, mặc áo truyền thống màu xanh ngọc trang nhã"
        )
    )

    fun createSampleScenes(): List<VideoScene> = listOf(
        VideoScene(
            id = "scene_1",
            orderIndex = 0,
            appearingCharacterIds = listOf("char_lan", "char_minh"),
            speakerCharacterId = "char_lan",
            isSpeakerUnclear = false,
            originalDialogue = "Minh, cậu ngồi đây nhé. Hôm nay nhóm mình thuyết trình đề tài văn hóa Việt Nam đấy.",
            actionSummary = "Lan quay sang Minh khi bắt đầu nói và chỉ tay vào chiếc ghế bên cạnh ở cụm 'ngồi đây nhé'; Minh đứng nghe và mỉm cười gật đầu.",
            actionCues = listOf(
                ActionTimelineCue(
                    id = "cue_1a",
                    triggerPhrase = "Minh,",
                    startRatio = 0.0f,
                    description = "Lan quay sang nhìn Minh khi bắt đầu nói",
                    gestureType = GestureType.TURN_TOWARD,
                    targetCharacterName = "Minh"
                ),
                ActionTimelineCue(
                    id = "cue_1b",
                    triggerPhrase = "ngồi đây nhé",
                    startRatio = 0.22f,
                    description = "Lan chỉ tay vào chiếc ghế bên cạnh ở cụm 'ngồi đây nhé'",
                    gestureType = GestureType.POINT_AT,
                    targetCharacterName = "Ghế bên cạnh"
                ),
                ActionTimelineCue(
                    id = "cue_1c",
                    triggerPhrase = "thuyết trình đề tài",
                    startRatio = 0.55f,
                    description = "Minh lắng nghe, mỉm cười và gật đầu phản ứng tự nhiên",
                    gestureType = GestureType.NOD_AGREE,
                    targetCharacterName = "Lan"
                )
            ),
            durationSec = 5.6f,
            shotType = ShotType.MEDIUM_TWO_SHOT,
            cropTransform = CropTransform(panX = 0f, panY = -0.04f, zoom = 1.0f),
            renderStatus = SceneRenderStatus.READY
        ),
        VideoScene(
            id = "scene_2",
            orderIndex = 1,
            appearingCharacterIds = listOf("char_minh", "char_lan", "char_thay_an"),
            speakerCharacterId = "char_minh",
            isSpeakerUnclear = false,
            originalDialogue = "Cảm ơn Lan nhé! Mình đã chuẩn bị xong phần hình ảnh minh họa cho cả nhóm rồi.",
            actionSummary = "Minh mở lời đáp lại Lan, tay chỉ nhẹ vào tập tài liệu; Lan và Thầy An đứng cạnh quan sát và mỉm cười đồng tình.",
            actionCues = listOf(
                ActionTimelineCue(
                    id = "cue_2a",
                    triggerPhrase = "Cảm ơn Lan nhé!",
                    startRatio = 0.0f,
                    description = "Minh quay sang Lan mỉm cười khi bắt đầu nói",
                    gestureType = GestureType.TURN_TOWARD,
                    targetCharacterName = "Lan"
                ),
                ActionTimelineCue(
                    id = "cue_2b",
                    triggerPhrase = "hình ảnh minh họa",
                    startRatio = 0.48f,
                    description = "Minh đưa tay mở tập tài liệu minh họa trước bàn",
                    gestureType = GestureType.HAND_GESTURE,
                    targetCharacterName = "Nhóm"
                )
            ),
            durationSec = 5.2f,
            shotType = ShotType.WIDE_GROUP,
            cropTransform = CropTransform(panX = 0f, panY = -0.02f, zoom = 0.98f),
            renderStatus = SceneRenderStatus.READY
        ),
        VideoScene(
            id = "scene_3",
            orderIndex = 2,
            appearingCharacterIds = listOf("char_thay_an", "char_me_minh", "char_minh", "char_lan"),
            speakerCharacterId = "char_thay_an",
            isSpeakerUnclear = false,
            originalDialogue = "Chào các em, thầy rất mong chờ phần trình bày sáng tạo của nhóm Minh và Lan hôm nay.",
            actionSummary = "Thầy An nâng nhẹ sổ bài giảng khích lệ nhóm sinh viên; Mẹ Minh, Minh và Lan chăm chú lắng nghe với ánh mắt hào hứng.",
            actionCues = listOf(
                ActionTimelineCue(
                    id = "cue_3a",
                    triggerPhrase = "Chào các em,",
                    startRatio = 0.0f,
                    description = "Thầy An hướng ánh nhìn ấm áp về phía Minh và Lan",
                    gestureType = GestureType.TURN_TOWARD,
                    targetCharacterName = "Minh & Lan"
                ),
                ActionTimelineCue(
                    id = "cue_3b",
                    triggerPhrase = "trình bày sáng tạo",
                    startRatio = 0.45f,
                    description = "Thầy An mở tay khích lệ ở cụm 'trình bày sáng tạo'; Mẹ Minh mỉm cười gật đầu",
                    gestureType = GestureType.HAND_GESTURE,
                    targetCharacterName = "Cả lớp"
                )
            ),
            durationSec = 5.8f,
            shotType = ShotType.MEDIUM_TWO_SHOT,
            cropTransform = CropTransform(panX = 0f, panY = -0.03f, zoom = 1.0f),
            renderStatus = SceneRenderStatus.READY
        )
    )

    fun createSampleDraft(): ProjectDraft = ProjectDraft(
        projectName = "Buổi thuyết trình Văn hóa Việt Nam",
        aspectRatio = AspectRatioOption.RATIO_16_9,
        rawScript = SAMPLE_SCRIPT,
        characters = createSampleCharacters(),
        scenes = createSampleScenes(),
        subtitlesEnabled = true,
        motionServiceMode = MotionServiceMode.CLOUD_AI_MOTION_SYNC,
        lastSavedTimestampMillis = System.currentTimeMillis()
    )
}
