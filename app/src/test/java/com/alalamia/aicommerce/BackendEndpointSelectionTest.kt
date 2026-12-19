package com.alalamia.aicommerce

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackendEndpointSelectionTest {
    @Test
    fun lastSuccessfulEndpointIsUsedForPairing() {
        assertEquals(
            "http://192.168.1.50:4711",
            BackendEndpointSelection.preferred(
                " http://192.168.1.50:4711/ ",
                "http://192.168.1.51:4711",
                "https://hub.example.com",
                "http://127.0.0.1:4711"
            )
        )
    }

    @Test
    fun manualAndSecureExternalEndpointsAreFallbacks() {
        assertEquals(
            "http://192.168.1.51:4711",
            BackendEndpointSelection.preferred(null, " http://192.168.1.51:4711/ ", "https://hub.example.com", null)
        )
        assertEquals(
            "https://hub.example.com",
            BackendEndpointSelection.preferred(null, " ", "https://hub.example.com/", "http://127.0.0.1:4711")
        )
    }

    @Test
    fun noConfiguredEndpointDoesNotInventLoopbackAddress() {
        assertNull(BackendEndpointSelection.preferred(null, " ", null, ""))
    }

    @Test
    fun candidatesTryManualThenLastSuccessfulLanDiscoveryAndExternalGateway() {
        assertEquals(
            listOf(
                "http://192.168.1.51:4711",
                "http://192.168.1.50:4711",
                "http://192.168.1.52:4711",
                "https://hub.example.ts.net",
                "http://127.0.0.1:4711"
            ),
            BackendEndpointSelection.candidates(
                " http://192.168.1.51:4711/ ",
                "http://192.168.1.50:4711",
                listOf("http://192.168.1.52:4711", "http://192.168.1.50:4711"),
                listOf("https://hub.example.ts.net", "https://hub.example.ts.net/"),
                "http://127.0.0.1:4711"
            )
        )
    }
}
