package com.norns.timesync.ntp

import android.os.SystemClock
import com.norns.timesync.data.AppPreferences
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import kotlin.math.max
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HighPrecisionNtpClient(
    private val sampleCount: Int = 5,
    private val timeoutMillis: Int = 1_500,
) {

    suspend fun sample(serverSpec: String): NtpSample = withContext(Dispatchers.IO) {
        val normalizedServerSpec = NtpServerSpecParser.normalizeOrDefault(serverSpec, AppPreferences.DEFAULT_SERVER_SPEC)
        val endpoints = NtpServerSpecParser.parseOrNull(normalizedServerSpec)
            ?: throw IOException("Invalid NTP server specification")
        var lastError: Throwable? = null
        for (endpoint in endpoints) {
            val measurements = mutableListOf<Measurement>()
            repeat(sampleCount) {
                try {
                    measurements += sampleEndpoint(endpoint.host.orEmpty(), endpoint.port.takeIf { it > 0 } ?: 123)
                } catch (error: Throwable) {
                    lastError = error
                }
            }
            if (measurements.isNotEmpty()) {
                return@withContext buildSample(endpoint.toString(), measurements)
            }
        }
        throw IOException(lastError?.message ?: "Unable to reach any NTP server")
    }

    private fun buildSample(serverLabel: String, measurements: List<Measurement>): NtpSample {
        val finalists = measurements.sortedBy { it.roundTripMillis }.take(minOf(3, measurements.size))
        val latestReference = finalists.maxOf { it.referenceElapsedRealtimeMillis }
        val totalWeight = finalists.sumOf { 1.0 / max(1.0, it.roundTripMillis) }
        val projectedReferenceTime = finalists.sumOf { measurement ->
            val weight = 1.0 / max(1.0, measurement.roundTripMillis)
            val projected = measurement.referenceTimeMillis + (latestReference - measurement.referenceElapsedRealtimeMillis)
            projected * weight
        } / totalWeight
        val averagedOffset = finalists.sumOf { it.offsetMillis / max(1.0, it.roundTripMillis) } / totalWeight
        val averagedRoundTrip = finalists.sumOf { it.roundTripMillis } / finalists.size
        return NtpSample(
            serverLabel = serverLabel,
            referenceTimeMillis = projectedReferenceTime.roundToLong(),
            referenceElapsedRealtimeMillis = latestReference,
            offsetMillis = averagedOffset,
            roundTripMillis = averagedRoundTrip,
            successfulSamples = measurements.size,
            requestedSamples = sampleCount,
        )
    }

    private fun sampleEndpoint(host: String, port: Int): Measurement {
        val socket = DatagramSocket()
        socket.soTimeout = timeoutMillis
        return socket.use {
            val buffer = ByteArray(NTP_PACKET_SIZE)
            buffer[0] = NTP_MODE_CLIENT.toByte()
            val requestTimeMillis = System.currentTimeMillis()
            val requestElapsedRealtimeMillis = SystemClock.elapsedRealtime()
            writeTimestamp(buffer, TRANSMIT_TIME_OFFSET, requestTimeMillis)

            val address = InetSocketAddress(host, port)
            socket.connect(address)
            socket.send(DatagramPacket(buffer, buffer.size, address))

            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            val responseTimeMillis = System.currentTimeMillis()
            val responseElapsedRealtimeMillis = SystemClock.elapsedRealtime()

            val originateTimeMillis = readTimestamp(buffer, ORIGINATE_TIME_OFFSET)
            val receiveTimeMillis = readTimestamp(buffer, RECEIVE_TIME_OFFSET)
            val transmitTimeMillis = readTimestamp(buffer, TRANSMIT_TIME_OFFSET)
            val destinationTimeMillis = responseTimeMillis.toDouble()
            val roundTripMillis = (destinationTimeMillis - requestTimeMillis) - (transmitTimeMillis - receiveTimeMillis)
            val offsetMillis = ((receiveTimeMillis - originateTimeMillis) + (transmitTimeMillis - destinationTimeMillis)) / 2.0
            val referenceElapsedRealtimeMillis = requestElapsedRealtimeMillis + ((responseElapsedRealtimeMillis - requestElapsedRealtimeMillis) / 2L)
            val referenceTimeMillis = (((requestTimeMillis + responseTimeMillis) / 2.0) + offsetMillis).roundToLong()
            Measurement(
                referenceTimeMillis = referenceTimeMillis,
                referenceElapsedRealtimeMillis = referenceElapsedRealtimeMillis,
                offsetMillis = offsetMillis,
                roundTripMillis = roundTripMillis.coerceAtLeast(0.0),
            )
        }
    }

    private fun writeTimestamp(buffer: ByteArray, offset: Int, timeMillis: Long) {
        val seconds = timeMillis / 1_000L + NTP_TIME_OFFSET_SECONDS
        val fraction = ((timeMillis % 1_000L) * 0x100000000L) / 1_000L
        write32(buffer, offset, seconds)
        write32(buffer, offset + 4, fraction)
    }

    private fun readTimestamp(buffer: ByteArray, offset: Int): Double {
        val seconds = read32(buffer, offset) - NTP_TIME_OFFSET_SECONDS
        val fraction = read32(buffer, offset + 4)
        return seconds * 1_000.0 + (fraction * 1_000.0 / 0x100000000L)
    }

    private fun write32(buffer: ByteArray, offset: Int, value: Long) {
        buffer[offset] = (value ushr 24).toByte()
        buffer[offset + 1] = (value ushr 16).toByte()
        buffer[offset + 2] = (value ushr 8).toByte()
        buffer[offset + 3] = value.toByte()
    }

    private fun read32(buffer: ByteArray, offset: Int): Long {
        return ((buffer[offset].toLong() and 0xff) shl 24) or
            ((buffer[offset + 1].toLong() and 0xff) shl 16) or
            ((buffer[offset + 2].toLong() and 0xff) shl 8) or
            (buffer[offset + 3].toLong() and 0xff)
    }

    private data class Measurement(
        val referenceTimeMillis: Long,
        val referenceElapsedRealtimeMillis: Long,
        val offsetMillis: Double,
        val roundTripMillis: Double,
    )

    companion object {
        private const val NTP_PACKET_SIZE = 48
        private const val NTP_MODE_CLIENT = 0x23
        private const val ORIGINATE_TIME_OFFSET = 24
        private const val RECEIVE_TIME_OFFSET = 32
        private const val TRANSMIT_TIME_OFFSET = 40
        private const val NTP_TIME_OFFSET_SECONDS = 2_208_988_800L
    }
}