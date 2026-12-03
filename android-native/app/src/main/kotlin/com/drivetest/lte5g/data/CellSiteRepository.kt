package com.drivetest.lte5g.data

import android.content.Context
import com.drivetest.lte5g.cloud.CloudConfigRepository
import com.drivetest.lte5g.export.CellSiteOverlay
import com.drivetest.lte5g.export.CellSiteParseResult
import com.drivetest.lte5g.export.CellSiteRecord
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

interface CellSiteHttpClient {
    fun get(urlString: String): String?
    fun put(urlString: String, jsonBody: String): Boolean
}

internal object UrlConnectionCellSiteHttpClient : CellSiteHttpClient {
    override fun get(urlString: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    override fun put(urlString: String, jsonBody: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonBody) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }
}

/**
 * Shared Cell Site database repository with offline-first local JSON persistence
 * and Firebase RTDB synchronization (`/fleet/cellSites.json`) between NOC Dashboard
 * and all field Android devices.
 */
object CellSiteRepository {

    private const val CACHE_FILENAME = "cell_sites_cache.json"

    private val _sites = MutableStateFlow<List<CellSiteRecord>>(emptyList())
    val sites: StateFlow<List<CellSiteRecord>> = _sites.asStateFlow()

    private val _updatedAt = MutableStateFlow(0L)
    val updatedAt: StateFlow<Long> = _updatedAt.asStateFlow()

    private val _syncStatus = MutableStateFlow("Idle")
    val syncStatus: StateFlow<String> = _syncStatus.asStateFlow()

    private var cacheFile: File? = null
    private var httpClient: CellSiteHttpClient = UrlConnectionCellSiteHttpClient
    private var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        cacheFile = File(context.applicationContext.filesDir, CACHE_FILENAME)
        httpClient = UrlConnectionCellSiteHttpClient
        ioDispatcher = Dispatchers.IO
        scope = CoroutineScope(SupervisorJob() + ioDispatcher)
        initialized = true
        loadLocalCache()
        refreshFromCloudAsync()
    }

    internal fun initForTesting(
        file: File,
        client: CellSiteHttpClient,
        dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
    ) {
        cacheFile = file
        httpClient = client
        ioDispatcher = dispatcher
        scope = CoroutineScope(SupervisorJob() + dispatcher)
        _sites.value = emptyList()
        _updatedAt.value = 0L
        _syncStatus.value = "Idle"
        initialized = true
        loadLocalCache()
    }

    fun importCsvAndSync(
        csvText: String,
        sourceLabel: String = "Android App",
        firebaseUrlOverride: String? = null,
        firebaseTokenOverride: String? = null
    ): CellSiteParseResult {
        val parsed = CellSiteOverlay.parseCsv(csvText)
        if (parsed.error != null || parsed.sites.isEmpty()) return parsed

        val now = System.currentTimeMillis()
        _sites.value = parsed.sites
        _updatedAt.value = now
        saveLocalCache(parsed.sites, now, sourceLabel)
        _syncStatus.value = "Saved ${parsed.sites.size} sectors locally"

        scope.launch(ioDispatcher) {
            val ok = pushToCloudSync(
                sites = parsed.sites,
                timestamp = now,
                sourceLabel = sourceLabel,
                firebaseUrlOverride = firebaseUrlOverride,
                firebaseTokenOverride = firebaseTokenOverride
            )
            _syncStatus.value = if (ok) {
                "Synced ${parsed.sites.size} sectors to Cloud"
            } else {
                "Saved locally (${parsed.sites.size} sectors; Cloud sync pending)"
            }
        }
        return parsed
    }

    fun clearAndSync(
        clearCloud: Boolean = true,
        firebaseUrlOverride: String? = null,
        firebaseTokenOverride: String? = null
    ) {
        val now = System.currentTimeMillis()
        _sites.value = emptyList()
        _updatedAt.value = now
        saveLocalCache(emptyList(), now, "Cleared")
        _syncStatus.value = "Cleared"
        if (clearCloud) {
            scope.launch(ioDispatcher) {
                pushToCloudSync(
                    sites = emptyList(),
                    timestamp = now,
                    sourceLabel = "Cleared",
                    firebaseUrlOverride = firebaseUrlOverride,
                    firebaseTokenOverride = firebaseTokenOverride
                )
            }
        }
    }

    fun refreshFromCloudAsync(
        firebaseUrlOverride: String? = null,
        firebaseTokenOverride: String? = null
    ) {
        scope.launch(ioDispatcher) {
            pullFromCloudSync(firebaseUrlOverride, firebaseTokenOverride)
        }
    }

    /**
     * Pulls `/fleet/cellSites.json` from Firebase RTDB and replaces the local cache
     * when the cloud snapshot has a newer `updatedAt` timestamp.
     */
    fun pullFromCloudSync(
        firebaseUrlOverride: String? = null,
        firebaseTokenOverride: String? = null
    ): Boolean {
        val url = buildCellSitesUrl(firebaseUrlOverride, firebaseTokenOverride) ?: return false
        val body = httpClient.get(url) ?: return false
        if (body.isBlank() || body.trim() == "null") return false

        val payload = deserializePayload(body) ?: return false
        if (payload.updatedAt > _updatedAt.value || (_sites.value.isEmpty() && payload.sites.isNotEmpty())) {
            _sites.value = payload.sites
            _updatedAt.value = payload.updatedAt
            saveLocalCache(payload.sites, payload.updatedAt, payload.source)
            _syncStatus.value = "Synced ${payload.sites.size} sectors from Cloud"
            return true
        }
        return false
    }

    fun pushToCloudSync(
        sites: List<CellSiteRecord>,
        timestamp: Long,
        sourceLabel: String = "Android App",
        firebaseUrlOverride: String? = null,
        firebaseTokenOverride: String? = null
    ): Boolean {
        val url = buildCellSitesUrl(firebaseUrlOverride, firebaseTokenOverride) ?: return false
        val json = serializePayload(sites, timestamp, sourceLabel)
        return httpClient.put(url, json)
    }

    internal data class CellSitesPayload(
        val updatedAt: Long,
        val source: String,
        val sites: List<CellSiteRecord>
    )

    internal fun serializePayload(
        sites: List<CellSiteRecord>,
        updatedAt: Long,
        source: String
    ): String {
        val root = JSONObject()
        root.put("updatedAt", updatedAt)
        root.put("source", source)
        root.put("count", sites.size)
        val arr = JSONArray()
        for (s in sites) {
            val obj = JSONObject()
            obj.put("siteName", s.siteName)
            obj.put("lat", s.latitude)
            obj.put("lon", s.longitude)
            obj.put("azimuth", s.azimuth)
            if (s.pci != null) obj.put("pci", s.pci)
            obj.put("beamwidth", s.beamwidth)
            obj.put("radiusM", s.radiusMeters)
            if (s.band.isNotBlank()) obj.put("band", s.band)
            if (s.operator.isNotBlank()) obj.put("operator", s.operator)
            arr.put(obj)
        }
        root.put("sites", arr)
        return root.toString()
    }

    internal fun deserializePayload(jsonText: String): CellSitesPayload? {
        return try {
            val root = JSONObject(jsonText)
            val ts = root.optLong("updatedAt", 0L)
            val source = root.optString("source", "Cloud")
            val arr = root.optJSONArray("sites") ?: JSONArray()
            val list = mutableListOf<CellSiteRecord>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", Double.NaN)
                val lon = o.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) continue
                val pci = if (o.has("pci") && !o.isNull("pci")) o.optInt("pci") else null
                list.add(
                    CellSiteRecord(
                        siteName = o.optString("siteName", "Site_$i"),
                        latitude = lat,
                        longitude = lon,
                        azimuth = o.optDouble("azimuth", 0.0),
                        pci = pci,
                        beamwidth = o.optDouble("beamwidth", 65.0),
                        radiusMeters = o.optDouble("radiusM", 400.0),
                        band = o.optString("band", ""),
                        operator = o.optString("operator", "")
                    )
                )
            }
            CellSitesPayload(updatedAt = ts, source = source, sites = list)
        } catch (_: Exception) {
            null
        }
    }

    private fun buildCellSitesUrl(
        firebaseUrlOverride: String?,
        firebaseTokenOverride: String?
    ): String? {
        val rawUrl = (firebaseUrlOverride ?: CloudConfigRepository.config.value.firebaseDbUrl)
            .trim()
            .trimEnd('/')
        if (rawUrl.isBlank()) return null
        val token = (firebaseTokenOverride ?: CloudConfigRepository.config.value.firebaseAuthToken).trim()
        val auth = if (token.isNotBlank()) "?auth=$token" else ""
        return "$rawUrl/fleet/cellSites.json$auth"
    }

    private fun loadLocalCache() {
        val file = cacheFile ?: return
        if (!file.exists()) return
        try {
            val payload = deserializePayload(file.readText(Charsets.UTF_8)) ?: return
            _sites.value = payload.sites
            _updatedAt.value = payload.updatedAt
            if (payload.sites.isNotEmpty()) {
                _syncStatus.value = "Loaded ${payload.sites.size} cached sectors"
            }
        } catch (_: Exception) {
            // Ignore malformed cache
        }
    }

    private fun saveLocalCache(sites: List<CellSiteRecord>, updatedAt: Long, source: String) {
        val file = cacheFile ?: return
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(serializePayload(sites, updatedAt, source), Charsets.UTF_8)
            tmp.renameTo(file)
        } catch (_: Exception) {
            // Non-fatal
        }
    }
}
