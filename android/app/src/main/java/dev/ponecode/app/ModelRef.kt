package dev.ponecode.app

data class ParsedModelRef(
    val providerID: String,
    val id: String,
    val variant: String? = null,
) {
    val wireRef: String
        get() = buildString {
            append(providerID)
            append('/')
            append(id)
            if (variant != null) {
                append('#')
                append(variant)
            }
        }
}

object ModelRef {
    fun parse(input: String): ParsedModelRef {
        val value = input.trim()
        val slash = value.indexOf('/')
        if (slash <= 0) throw invalid()
        val provider = value.substring(0, slash)
        val rest = value.substring(slash + 1)
        if (provider.contains('#') || rest.isEmpty()) throw invalid()
        val hash = rest.indexOf('#')
        val id = if (hash == -1) rest else rest.substring(0, hash)
        val variant = if (hash == -1) null else rest.substring(hash + 1)
        if (id.isEmpty()) throw invalid()
        if (variant != null && (variant.isEmpty() || variant.contains('#'))) throw invalid()
        return ParsedModelRef(provider, id, variant)
    }

    private fun invalid() = IllegalArgumentException("Referensi model harus berbentuk provider/model")
}
