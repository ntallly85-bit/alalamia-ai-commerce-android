package com.alalamia.aicommerce

/** Select the exact endpoint used by the latest successful provisioning before pairing. */
internal object BackendEndpointSelection {
    fun candidates(
        manual: String?,
        lastSuccessful: String?,
        discovered: List<String>,
        external: List<String>,
        fallback: String?
    ): List<String> {
        return (listOfNotNull(manual, lastSuccessful) + discovered + external + listOfNotNull(fallback))
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotBlank() }
            .distinct()
    }

    fun preferred(
        lastSuccessful: String?,
        manual: String?,
        external: String?,
        fallback: String?
    ): String? {
        for (candidate in listOf(lastSuccessful, manual, external, fallback)) {
            val normalized = candidate?.trim()?.trimEnd('/')
            if (!normalized.isNullOrBlank()) return normalized
        }
        return null
    }
}
