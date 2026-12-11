package app.androidflow.core

import kotlinx.serialization.Serializable

/** What a model does in the pipeline. */
enum class ModelKind { VAD, DENOISER, ASR, CLEANUP, REFORMATTER }

/** Which runtime loads it, and how. */
enum class ModelEngine { SILERO, GTCRN, PARAKEET, MOONSHINE, LLAMA }

/** One file of a model. [sha256] is null for small text files, which are checked by size only. */
@Serializable
data class ModelFile(val name: String, val url: String, val bytes: Long, val sha256: String?)

data class ModelSpec(
    val id: String,
    val kind: ModelKind,
    val engine: ModelEngine,
    val name: String,
    val description: String,
    val files: List<ModelFile>,
    /** Below this much phone RAM the model is not offered. */
    val minRamGb: Int,
    /** At or above this the model is marked recommended for its kind. */
    val recommendedRamGb: Int,
    /** Approximate resident memory while loaded, measured with sherpa-onnx / llama.cpp on 4 threads. */
    val ramUseMb: Int,
    val license: String,
    val credit: String,
) {
    val totalBytes: Long get() = files.sumOf { it.bytes }
}

object ModelCatalog {
    private fun hf(repo: String, rev: String, name: String, bytes: Long, sha: String?) =
        ModelFile(name, "https://huggingface.co/$repo/resolve/$rev/$name", bytes, sha)

    private fun gh(path: String, name: String, bytes: Long, sha: String) =
        ModelFile(name, "https://github.com/k2-fsa/sherpa-onnx/releases/download/$path", bytes, sha)

    private const val PARAKEET = "csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8"
    private const val PARAKEET_REV = "ed5d745623472f97cfc2e6c2916ee248798fc5a8"
    private const val MOON_BASE = "csukuangfj/sherpa-onnx-moonshine-base-en-int8"
    private const val MOON_BASE_REV = "052b0798ad1bf046a140fdd4efcd9426530fa3f5"
    private const val MOON_TINY = "csukuangfj/sherpa-onnx-moonshine-tiny-en-int8"
    private const val MOON_TINY_REV = "bf2b762c076d8ea61e2af0b3851c9564fb77552e"

    val all: List<ModelSpec> = listOf(
        ModelSpec(
            id = "silero-vad", kind = ModelKind.VAD, engine = ModelEngine.SILERO,
            name = "Silero VAD", description = "Finds speech and trims silence before transcription. Same detector as Ultra Mac.",
            files = listOf(gh("asr-models/silero_vad.onnx", "silero_vad.onnx", 643_854, "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6")),
            minRamGb = 0, recommendedRamGb = 0, ramUseMb = 20, license = "MIT", credit = "Silero Team",
        ),
        ModelSpec(
            id = "gtcrn", kind = ModelKind.DENOISER, engine = ModelEngine.GTCRN,
            name = "GTCRN noise removal", description = "A tiny real-time speech enhancer. Used at gentle strength by default.",
            files = listOf(gh("speech-enhancement-models/gtcrn_simple.onnx", "gtcrn_simple.onnx", 535_638, "e77603ac0c23dac3227dd2d7135b3a585cbee2679048aecfa886657d3ae1b534")),
            minRamGb = 0, recommendedRamGb = 0, ramUseMb = 20, license = "MIT", credit = "Xiaobin Rong et al.",
        ),
        ModelSpec(
            id = "parakeet-v3", kind = ModelKind.ASR, engine = ModelEngine.PARAKEET,
            name = "Parakeet TDT 0.6B v3", description = "Best accuracy. Punctuates and capitalises. The model Ultra Mac uses.",
            files = listOf(
                hf(PARAKEET, PARAKEET_REV, "encoder.int8.onnx", 652_282_294, "1afbe69c1ffdabee94755f42e4daf1d93549131a3da11356bda84fcef0f2c479"),
                hf(PARAKEET, PARAKEET_REV, "decoder.int8.onnx", 11_845_274, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
                hf(PARAKEET, PARAKEET_REV, "joiner.int8.onnx", 6_355_277, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
                hf(PARAKEET, PARAKEET_REV, "tokens.txt", 93_939, null),
            ),
            minRamGb = 6, recommendedRamGb = 8, ramUseMb = 1000, license = "CC-BY-4.0", credit = "NVIDIA",
        ),
        ModelSpec(
            id = "moonshine-base", kind = ModelKind.ASR, engine = ModelEngine.MOONSHINE,
            name = "Moonshine Base (English)", description = "Lighter and quick, a little less accurate.",
            files = listOf(
                hf(MOON_BASE, MOON_BASE_REV, "preprocess.onnx", 14_077_290, "ffa630d395c5ccf76f5d4954be5b882df76aaf6491519ec01fd82ea7a3819fb2"),
                hf(MOON_BASE, MOON_BASE_REV, "encode.int8.onnx", 50_311_494, "7e38770f776f2e5583a53b052936005df2ba5c833d7e09c2a5fd796b94bf73e2"),
                hf(MOON_BASE, MOON_BASE_REV, "uncached_decode.int8.onnx", 122_120_451, "c01f4b35093bcac20d352d23a75a539e772964579f9d024a90e5e6f09cae9987"),
                hf(MOON_BASE, MOON_BASE_REV, "cached_decode.int8.onnx", 99_983_837, "2db74e51cedf64a8b1be3c8192e0bb5e4923af0e90bd9e87f8e8771873f8ea03"),
                hf(MOON_BASE, MOON_BASE_REV, "tokens.txt", 436_688, null),
            ),
            minRamGb = 4, recommendedRamGb = 6, ramUseMb = 470, license = "MIT", credit = "Useful Sensors",
        ),
        ModelSpec(
            id = "moonshine-tiny", kind = ModelKind.ASR, engine = ModelEngine.MOONSHINE,
            name = "Moonshine Tiny (English)", description = "Smallest and fastest, for 4 GB phones.",
            files = listOf(
                hf(MOON_TINY, MOON_TINY_REV, "preprocess.onnx", 6_800_738, "f33addce61a143460fe753b5ee5b7db255e5140b5b779c065b94f6c83ff0bf4e"),
                hf(MOON_TINY, MOON_TINY_REV, "encode.int8.onnx", 18_249_187, "8774dfba578de027ec6595c2c654a0836434489bc963a0db124a7f181f571acb"),
                hf(MOON_TINY, MOON_TINY_REV, "uncached_decode.int8.onnx", 53_216_096, "216737000dd5881a17aa043f6bbd286add33e4c3b0ae257153e2ec15438bdc41"),
                hf(MOON_TINY, MOON_TINY_REV, "cached_decode.int8.onnx", 45_264_830, "2aff28bba6a03d8dcf5c9feac45462629bae37317442299f28115ad09da773f6"),
                hf(MOON_TINY, MOON_TINY_REV, "tokens.txt", 436_688, null),
            ),
            minRamGb = 3, recommendedRamGb = 4, ramUseMb = 250, license = "MIT", credit = "Useful Sensors",
        ),
        ModelSpec(
            id = "s1-mini", kind = ModelKind.CLEANUP, engine = ModelEngine.LLAMA,
            name = "S1-mini by Superwhisper", description = "Removes fillers, fixes self-corrections, punctuates. Same file and prompt as Ultra Mac.",
            files = listOf(hf("superwhisper/s1-mini-GGUF", "34add00a48a2e5d24e5a4ee5405a99620a3a240c", "s1-mini-q4_k_m.gguf", 484_219_808, "3b41ebe2502cbd03e811d5d16b022f5ab551eda58d62597d152f89535003c634")),
            minRamGb = 4, recommendedRamGb = 6, ramUseMb = 650, license = "Apache-2.0 (naming clause)", credit = "Superwhisper",
        ),
        ModelSpec(
            id = "qwen3-0.6b", kind = ModelKind.REFORMATTER, engine = ModelEngine.LLAMA,
            name = "Qwen3 0.6B", description = "Formats emails, lists and formal text, and edits by voice.",
            files = listOf(hf("unsloth/Qwen3-0.6B-GGUF", "50968a4468ef4233ed78cd7c3de230dd1d61a56b", "Qwen3-0.6B-Q4_K_M.gguf", 396_705_472, "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a")),
            minRamGb = 6, recommendedRamGb = 8, ramUseMb = 600, license = "Apache-2.0", credit = "Qwen Team, Alibaba",
        ),
        ModelSpec(
            id = "gemma3-270m", kind = ModelKind.REFORMATTER, engine = ModelEngine.LLAMA,
            name = "Gemma 3 270M", description = "Tiny formatter for phones with less memory.",
            files = listOf(hf("unsloth/gemma-3-270m-it-GGUF", "c90975dbd40c0c7b275fefaae758c3415c906238", "gemma-3-270m-it-Q8_0.gguf", 291_546_144, "d156a5159f2f79c1b1d53c7c1cc20f1ff28ab8d00f17a292620aad13399b9698")),
            minRamGb = 4, recommendedRamGb = 4, ramUseMb = 420, license = "Gemma Terms of Use", credit = "Google",
        ),
        ModelSpec(
            id = "qwen3-1.7b", kind = ModelKind.REFORMATTER, engine = ModelEngine.LLAMA,
            name = "Qwen3 1.7B", description = "Best formatting quality, for phones with 12 GB or more.",
            files = listOf(hf("unsloth/Qwen3-1.7B-GGUF", "d7f544eead698dbd1f15126ef60b45a1e1933222", "Qwen3-1.7B-Q4_K_M.gguf", 1_107_409_472, "b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897")),
            minRamGb = 12, recommendedRamGb = 12, ramUseMb = 1500, license = "Apache-2.0", credit = "Qwen Team, Alibaba",
        ),
    )

    fun byId(id: String): ModelSpec? = all.firstOrNull { it.id == id }
    fun ofKind(kind: ModelKind): List<ModelSpec> = all.filter { it.kind == kind }
}

/** What the phone has. Built on Android from ActivityManager, Build and StatFs. */
data class DeviceProfile(
    val totalRamGb: Double,
    val cpuCores: Int,
    val abi: String,
    val sdk: Int,
    val freeStorageBytes: Long,
    val model: String = "",
)

enum class Fit { RECOMMENDED, WORKS, TOO_HEAVY, UNSUPPORTED }

object Compatibility {
    /** Phones report a little less than their advertised RAM (8 GB shows as ~7.4). */
    private fun advertisedGb(device: DeviceProfile): Int = kotlin.math.ceil(device.totalRamGb - 0.25).toInt()

    fun fit(spec: ModelSpec, device: DeviceProfile): Fit {
        if (device.abi != "arm64-v8a" && device.abi != "x86_64") return Fit.UNSUPPORTED
        val ram = advertisedGb(device)
        return when {
            ram < spec.minRamGb -> Fit.TOO_HEAVY
            ram >= spec.recommendedRamGb && recommendedPack(device).contains(spec.id) -> Fit.RECOMMENDED
            else -> Fit.WORKS
        }
    }

    /** The default set of model ids for this phone: one per kind. */
    fun recommendedPack(device: DeviceProfile): List<String> {
        val ram = advertisedGb(device)
        return when {
            ram >= 12 -> listOf("silero-vad", "gtcrn", "parakeet-v3", "s1-mini", "qwen3-1.7b")
            ram >= 8 -> listOf("silero-vad", "gtcrn", "parakeet-v3", "s1-mini", "qwen3-0.6b")
            ram >= 6 -> listOf("silero-vad", "gtcrn", "moonshine-base", "s1-mini", "gemma3-270m")
            else -> listOf("silero-vad", "gtcrn", "moonshine-tiny", "s1-mini")
        }
    }

    /**
     * Whether the cleanup and reformatter models may stay loaded at the same time as speech.
     * Below 8 GB they are loaded one after another and released straight away.
     */
    fun canKeepAllWarm(device: DeviceProfile): Boolean = advertisedGb(device) >= 8
}
