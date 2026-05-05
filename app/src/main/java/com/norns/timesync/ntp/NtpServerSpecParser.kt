package com.norns.timesync.ntp

import java.net.URI
import java.net.URISyntaxException

object NtpServerSpecParser {

    fun parseOrNull(serverSpec: String): List<URI>? {
        val rawEntries = serverSpec
            .split('|', ',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (rawEntries.isEmpty()) {
            return null
        }
        val uris = mutableListOf<URI>()
        for (raw in rawEntries) {
            try {
                uris += normalizeToUri(raw)
            } catch (_: URISyntaxException) {
                return null
            }
        }
        return uris
    }

    fun normalizeOrDefault(serverSpec: String, defaultServerSpec: String): String {
        return serverSpec.trim().ifBlank { defaultServerSpec }
    }

    private fun normalizeToUri(value: String): URI {
        if (value.startsWith("ntp:")) {
            return validateUri(URI(value))
        }
        if (value.contains("://")) {
            return validateUri(URI(value))
        }
        val host = value.substringBefore(':')
        val portSuffix = value.substringAfter(':', missingDelimiterValue = "")
        return if (portSuffix.isBlank()) {
            validateUri(URI("ntp://$host"))
        } else {
            val port = portSuffix.toIntOrNull() ?: throw URISyntaxException(value, "Bad port")
            validateUri(URI("ntp://$host:$port"))
        }
    }

    private fun validateUri(uri: URI): URI {
        if (!uri.isAbsolute) throw URISyntaxException(uri.toString(), "Relative URI not supported")
        if (uri.scheme != "ntp") throw URISyntaxException(uri.toString(), "Only ntp:// URIs are supported")
        if (uri.host.isNullOrBlank()) throw URISyntaxException(uri.toString(), "Host is missing")
        return uri
    }
}