package com.moaad.tucsonscan

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

data class Dtc(val code: String, val kind: String) {
    val description: String get() = DTC_INFO[code] ?: "No built-in description. Look the code up for Hyundai Tucson."
}
data class MilStatus(val milOn: Boolean, val count: Int)
data class LiveReadings(
    val rpm: Int?, val speed: Int?, val coolant: Int?,
    val load: Int?, val throttle: Int?, val intake: Int?
)

/** Talks to a Bluetooth Classic (SPP) ELM327 adapter. Tucson 2023 uses ISO 15765-4 CAN; ATSP0 auto-detects it. */
class ObdClient {
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private val lock = Mutex() // keeps live-data polling from interleaving with scan/clear

    @SuppressLint("MissingPermission")
    suspend fun connect(device: BluetoothDevice) = lock.withLock {
        withContext(Dispatchers.IO) {
            closeInternal()
            val s = device.createRfcommSocketToServiceRecord(SPP)
            s.connect()
            socket = s; input = s.inputStream; output = s.outputStream
            send("ATZ", 3000)
            send("ATE0"); send("ATL0"); send("ATS0"); send("ATH0"); send("ATSP0")
            val r = send("0100", 12000)
            if (r.contains("UNABLE") || r.contains("ERROR") || r.contains("CAN")) {
                closeInternal()
                error("Adapter connected, but the car didn't answer. Turn ignition ON and retry.")
            }
        }
    }

    suspend fun close() = lock.withLock { closeInternal() }
    fun closeNow() = closeInternal()

    private fun closeInternal() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null; input = null; output = null
    }

    suspend fun milStatus(): MilStatus? = lock.withLock {
        withContext(Dispatchers.IO) {
            val d = pid("01") ?: return@withContext null
            MilStatus(milOn = (d[0] and 0x80) != 0, count = d[0] and 0x7F)
        }
    }

    /** Stored (03), pending (07) and permanent (0A) codes. */
    suspend fun readAll(): List<Dtc> = lock.withLock {
        withContext(Dispatchers.IO) {
            (readMode("03", "Stored") + readMode("07", "Pending") + readMode("0A", "Permanent"))
                .distinctBy { it.code + it.kind }
        }
    }

    /** Mode 04. Returns true if an ECU acknowledged (0x44). Permanent codes are NOT cleared by this. */
    suspend fun clearCodes(): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            val r = send("04", 8000)
            frames(r).any { it.firstOrNull() == 0x44 }
        }
    }

    suspend fun readLive(): LiveReadings = lock.withLock {
        withContext(Dispatchers.IO) {
            LiveReadings(
                rpm = pid("0C")?.takeIf { it.size >= 2 }?.let { (it[0] * 256 + it[1]) / 4 },
                speed = pid("0D")?.get(0),
                coolant = pid("05")?.let { it[0] - 40 },
                load = pid("04")?.let { it[0] * 100 / 255 },
                throttle = pid("11")?.let { it[0] * 100 / 255 },
                intake = pid("0F")?.let { it[0] - 40 }
            )
        }
    }

    // ---- low level ----

    private fun send(cmd: String, timeoutMs: Long = 5000): String {
        val out = output ?: error("Not connected")
        val inp = input ?: error("Not connected")
        while (inp.available() > 0) inp.read()
        out.write((cmd + "\r").toByteArray()); out.flush()
        val sb = StringBuilder()
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (inp.available() > 0) {
                val c = inp.read().toChar()
                if (c == '>') break
                sb.append(c)
            } else Thread.sleep(15)
        }
        return sb.toString().replace('\r', '\n').lines().map { it.trim().uppercase() }
            .filter { it.isNotEmpty() && it != cmd && !it.startsWith("SEARCHING") }
            .joinToString("\n")
    }

    /** Splits a response into one byte list per ECU reply, reassembling CAN multi-frame ("0:", "1:" lines). */
    private fun frames(resp: String): List<List<Int>> {
        val groups = mutableListOf<MutableList<Int>>()
        val lenLine = Regex("^[0-9A-F]{3}$")
        val prefix = Regex("^[0-9A-F]:(.*)$")
        for (line in resp.lines()) {
            if (lenLine.matches(line)) continue
            val m = prefix.find(line)
            val data = (m?.groupValues?.get(1) ?: line).trim().split(" ")
                .mapNotNull { if (it.length == 2) it.toIntOrNull(16) else null }
            if (m == null) groups += data.toMutableList() else groups.lastOrNull()?.addAll(data)
        }
        return groups
    }

    private fun pid(pid: String): List<Int>? {
        val r = send("01$pid")
        if (r.contains("NO DATA") || r.contains("UNABLE") || r.contains("ERROR")) return null
        val want = pid.toInt(16)
        return frames(r).firstOrNull { it.size >= 3 && it[0] == 0x41 && it[1] == want }?.drop(2)
    }

    private fun readMode(mode: String, kind: String): List<Dtc> {
        val r = send(mode, 8000)
        if (r.contains("NO DATA")) return emptyList()
        val respId = mode.toInt(16) + 0x40
        val result = mutableListOf<Dtc>()
        for (g in frames(r)) {
            if (g.size < 2 || g[0] != respId) continue
            var p = 2
            repeat(g[1]) {
                if (p + 1 < g.size) {
                    val a = g[p]; val b = g[p + 1]; p += 2
                    if (a != 0 || b != 0) result += Dtc(decode(a, b), kind)
                }
            }
        }
        return result
    }

    private fun decode(a: Int, b: Int): String {
        val letter = "PCBU"[a shr 6]
        val d1 = (a shr 4) and 3
        val d2 = a and 0xF
        return "%c%d%X%02X".format(letter, d1, d2, b)
    }

    companion object {
        private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}

val DTC_INFO = mapOf(
    "P0011" to "Intake camshaft timing over-advanced (Bank 1)",
    "P0016" to "Crankshaft/camshaft position correlation (Bank 1 Sensor A)",
    "P0087" to "Fuel rail/system pressure too low",
    "P0101" to "Mass air flow sensor range/performance",
    "P0113" to "Intake air temperature sensor circuit high",
    "P0128" to "Coolant thermostat below regulating temperature",
    "P0171" to "System too lean (Bank 1)",
    "P0172" to "System too rich (Bank 1)",
    "P0174" to "System too lean (Bank 2)",
    "P0191" to "Fuel rail pressure sensor range/performance",
    "P0299" to "Turbo/supercharger underboost",
    "P0300" to "Random/multiple cylinder misfire detected",
    "P0301" to "Cylinder 1 misfire detected",
    "P0302" to "Cylinder 2 misfire detected",
    "P0303" to "Cylinder 3 misfire detected",
    "P0304" to "Cylinder 4 misfire detected",
    "P0335" to "Crankshaft position sensor A circuit",
    "P0340" to "Camshaft position sensor A circuit (Bank 1)",
    "P0420" to "Catalyst system efficiency below threshold (Bank 1)",
    "P0441" to "EVAP system incorrect purge flow",
    "P0442" to "EVAP system leak detected (small leak)",
    "P0455" to "EVAP system leak detected (large leak)",
    "P0456" to "EVAP system leak detected (very small leak)",
    "P0562" to "System voltage low",
    "P0563" to "System voltage high",
    "P0606" to "ECM/PCM processor fault",
    "P0700" to "Transmission control system (MIL request)",
    "U0100" to "Lost communication with ECM/PCM"
)
