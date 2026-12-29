package com.jossephus.valet.service.asr

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * Model files bundled in `assets/models/` (fetched by `make models`, never
 * committed). `tinyasr_load_file` needs real paths, so they're copied into
 * `filesDir` once and reused; a size mismatch (new APK, interrupted copy)
 * triggers a fresh copy.
 */
object AsrModels {
    const val ASR = "am.tzf"
    const val VAD = "silero_vad.onnx"
    const val PARA = "tinypar.tpar"
    private const val ASSET_DIR = "models"

    data class Paths(val asr: File, val vad: File, val para: File?)

    @Throws(IOException::class)
    fun install(context: Context): Paths {
        val dir = File(context.filesDir, ASSET_DIR).apply { mkdirs() }
        val available = context.assets.list(ASSET_DIR)?.toSet().orEmpty()
        fun copy(name: String): File? {
            if (name !in available) return null
            val target = File(dir, name)
            val expected = context.assets.openFd("$ASSET_DIR/$name").use { it.length }
            if (target.length() == expected) return target
            val partial = File(dir, "$name.part")
            context.assets.open("$ASSET_DIR/$name").use { input ->
                partial.outputStream().use { output -> input.copyTo(output, 1 shl 20) }
            }
            if (!partial.renameTo(target)) throw IOException("cannot install $name")
            return target
        }
        val asr = copy(ASR) ?: throw IOException("model $ASR missing from the APK (run `make models`)")
        val vad = copy(VAD) ?: throw IOException("model $VAD missing from the APK (run `make models`)")
        return Paths(asr, vad, copy(PARA))
    }
}
