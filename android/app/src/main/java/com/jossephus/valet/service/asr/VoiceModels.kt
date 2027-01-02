package com.jossephus.valet.service.asr

import com.jossephus.valet.download.DownloadableFile

/**
 * The voice models Valet can download. A static list, not a server-side catalog: each entry pins
 * exact files and checksums, so adding a model is a code change reviewed like any other.
 *
 * Each runtime is a subclass, because each engine needs different files in different roles;
 * [AsrEngine] switches on it, so a new runtime can't be added without teaching the engine to load
 * it.
 */
sealed interface VoiceModel {
    /** Stable id, stored in preferences; never rename one that has shipped. */
    val id: String

    /** Shown in lists: "Amharic", with [engine] ("TinyASR") under it. */
    val languageName: String
    val engine: String
    val title: String
        get() = "$languageName · $engine"

    /** Language code passed to the recognizer. */
    val language: String
    val license: String
    val files: List<DownloadableFile>

    /** Compressed size of everything, for "Download (39 MB)". */
    val downloadBytes: Long
        get() = files.sumOf { it.gzBytes }
}

/** A model run by tinyasr: a language model plus the shared VAD and punctuation models. */
data class TinyAsrModel(
    override val id: String,
    override val languageName: String,
    override val language: String,
    val asr: DownloadableFile,
    val vad: DownloadableFile,
    val para: DownloadableFile?,
) : VoiceModel {
    override val engine = "TinyASR"
    override val license = "MIT"
    override val files = listOfNotNull(asr, vad, para)
}

object VoiceModels {
    /** TelegramMessenger/TinyASR commit the checksums below were taken from. */
    private const val TINYASR_REVISION = "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"
    private const val TINYASR_URL =
        "https://huggingface.co/TelegramMessenger/TinyASR/resolve/$TINYASR_REVISION/models"

    private fun tinyasrFile(name: String, sha256: String, bytes: Long, gzBytes: Long) =
        DownloadableFile(name, "$TINYASR_URL/$name.gz", sha256, bytes, gzBytes)

    private val TINYASR_VAD =
        tinyasrFile(
            "silero_vad.onnx",
            "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31",
            2_204_103,
            1_936_861,
        )
    private val TINYASR_PARA =
        tinyasrFile(
            "tinypar.tpar",
            "0a1d94dd4580a67ba3a38946ff66681e2640bf02e411604410a12b6103896ac9",
            809_036,
            714_826,
        )

    val TINYASR_AMHARIC =
        TinyAsrModel(
            id = "tinyasr-am",
            languageName = "Amharic",
            language = "am",
            asr =
                tinyasrFile(
                    "am.tzf",
                    "a055c0c0e7b50a5ee20f1a7185f8da096138e3f6f863abac93cb2eae8f4b59e6",
                    41_182_851,
                    36_730_123,
                ),
            vad = TINYASR_VAD,
            para = TINYASR_PARA,
        )

    val TINYASR_ARABIC =
        TinyAsrModel(
            id = "tinyasr-ar",
            languageName = "Arabic",
            language = "ar",
            asr =
                tinyasrFile(
                    "ar.tzf",
                    "9d7104277ee5cb5e6e2b66ad135ea1eea841ea43b1eb4108227e1ad47bcfaf41",
                    47_732_701,
                    31_288_180,
                ),
            vad = TINYASR_VAD,
            para = TINYASR_PARA,
        )

    val ALL: List<VoiceModel> = listOf(TINYASR_AMHARIC, TINYASR_ARABIC)
    val DEFAULT: VoiceModel = TINYASR_AMHARIC

    /** "Change" and the radio buttons only show once there's more than one to pick from. */
    val choosable: Boolean
        get() = ALL.size > 1

    fun byId(id: String?): VoiceModel? = ALL.firstOrNull { it.id == id }
}
