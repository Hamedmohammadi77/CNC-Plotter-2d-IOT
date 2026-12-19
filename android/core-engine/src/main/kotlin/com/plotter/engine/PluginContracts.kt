package com.plotter.engine

enum class PluginCategory(val label: String) {
    CALIBRATION("Calibration"),
    GENERATIVE("Generative"),
    IMAGE_CV("Image / CV"),
    TEXT("Text")
}

sealed interface ParamSpec {
    val key: String
    val label: String

    data class FloatRange(
        override val key: String,
        override val label: String,
        val default: Float,
        val min: Float,
        val max: Float,
        val step: Float = 0.5f
    ) : ParamSpec

    data class IntRange(
        override val key: String,
        override val label: String,
        val default: Int,
        val min: Int,
        val max: Int
    ) : ParamSpec

    data class Toggle(
        override val key: String,
        override val label: String,
        val default: Boolean
    ) : ParamSpec

    data class Choice(
        override val key: String,
        override val label: String,
        val default: String,
        val options: List<String>
    ) : ParamSpec
}

data class ParamValues(
    val raw: Map<String, Any> = emptyMap()
) {
    fun float(spec: ParamSpec.FloatRange): Float {
        val value = (raw[spec.key] as? Number)?.toFloat() ?: spec.default
        return value.coerceIn(spec.min, spec.max)
    }

    fun int(spec: ParamSpec.IntRange): Int {
        val value = (raw[spec.key] as? Number)?.toInt() ?: spec.default
        return value.coerceIn(spec.min, spec.max)
    }

    fun bool(spec: ParamSpec.Toggle): Boolean =
        raw[spec.key] as? Boolean ?: spec.default

    fun choice(spec: ParamSpec.Choice): String {
        val value = raw[spec.key] as? String ?: spec.default
        return if (value in spec.options) value else spec.default
    }

    fun with(key: String, value: Any): ParamValues = ParamValues(raw + (key to value))
}

interface VectorGeneratorPlugin {
    val id: String
    val displayName: String
    val description: String
    val category: PluginCategory
        get() = PluginCategory.CALIBRATION
    val parameters: List<ParamSpec>
    fun generate(bed: BedBounds, params: ParamValues = ParamValues()): VectorDocument
}

interface VectorFilterPlugin {
    val id: String
    val displayName: String
    val parameters: List<ParamSpec>
    fun apply(document: VectorDocument, params: ParamValues = ParamValues()): VectorDocument
}