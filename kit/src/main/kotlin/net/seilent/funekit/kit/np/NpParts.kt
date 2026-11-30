package net.seilent.funekit.kit.np

const val NP_OPAQUE = 256

data class NpParts(
    val content: Int = NP_OPAQUE,
    val back: Int = NP_OPAQUE,
    val rings: Int = NP_OPAQUE,
    val status: Int = NP_OPAQUE,
    val title: Int = NP_OPAQUE,
    val top: Int = NP_OPAQUE,
)
