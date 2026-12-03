package com.drivetest.lte5g.ui.sessions

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drivetest.lte5g.ai.GeminiAdvisorState
import com.drivetest.lte5g.ai.GeminiRfAdvisor
import com.drivetest.lte5g.cloud.CloudConfigRepository
import com.drivetest.lte5g.cloud.CloudUploadStatus
import com.drivetest.lte5g.cloud.GoogleDriveAutoUploader
import com.drivetest.lte5g.data.CellSiteRepository
import com.drivetest.lte5g.data.SessionDiagnostics
import com.drivetest.lte5g.data.SessionRepository
import com.drivetest.lte5g.data.analytics.RfAnalyticsEngine
import com.drivetest.lte5g.export.CellSiteOverlay
import com.drivetest.lte5g.export.GisExporter
import com.drivetest.lte5g.export.KmlExportOptions
import com.drivetest.lte5g.export.KmlExporter
import com.drivetest.lte5g.export.PdfReportExporter
import com.drivetest.lte5g.model.DriveTestSession
import com.drivetest.lte5g.model.RatLockMode
import com.drivetest.lte5g.service.DriveTestForegroundService
import com.drivetest.lte5g.ui.dashboard.getRsrpColor
import com.drivetest.lte5g.ui.dashboard.sim2RsrpColor
import com.drivetest.lte5g.ui.map.RouteColorMode
import com.drivetest.lte5g.ui.map.dualSimBenchmarkComparison
import com.drivetest.lte5g.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SessionsScreen(
    modifier: Modifier = Modifier,
    onNavigateToMap: (() -> Unit)? = null,
    onNavigateToAnalytics: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isRecording by DriveTestForegroundService.isRecording.collectAsStateWithLifecycle()
    val ratLockMode by DriveTestForegroundService.ratLockMode.collectAsStateWithLifecycle()
    val measurementCadence by DriveTestForegroundService.measurementCadence.collectAsStateWithLifecycle()
    val activeSession by SessionRepository.activeSession.collectAsStateWithLifecycle()
    val allSessions by SessionRepository.sessions.collectAsStateWithLifecycle()
    val sharedCellSites by CellSiteRepository.sites.collectAsStateWithLifecycle()
    val sessionStatuses by CloudConfigRepository.sessionStatuses.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var sessionToExportKmz by remember { mutableStateOf<DriveTestSession?>(null) }
    var sessionForKmzOptions by remember { mutableStateOf<DriveTestSession?>(null) }
    var kmzExportOptions by remember { mutableStateOf(KmlExportOptions()) }
    var sessionToExportCsv by remember { mutableStateOf<DriveTestSession?>(null) }
    var sessionToExportPdf by remember { mutableStateOf<DriveTestSession?>(null) }
    var sessionToExportGeoJson by remember { mutableStateOf<DriveTestSession?>(null) }
    var sessionToExportMapInfo by remember { mutableStateOf<DriveTestSession?>(null) }
    var sessionForExportMenu by remember { mutableStateOf<DriveTestSession?>(null) }

    var showNewSessionDialog by remember { mutableStateOf(false) }
    var sessionNameInput by remember { mutableStateOf("") }

    var sessionToRename by remember { mutableStateOf<DriveTestSession?>(null) }
    var renameInput by remember { mutableStateOf("") }

    var sessionToDelete by remember { mutableStateOf<DriveTestSession?>(null) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        SessionRepository.reconcileEmptyRecoveredSessionsFromCloudAsync()
        com.drivetest.lte5g.cloud.CloudTelemetrySyncManager.flushOfflineQueueIfAny()
    }

    androidx.compose.runtime.LaunchedEffect(sessionForExportMenu?.id) {
        val target = sessionForExportMenu ?: return@LaunchedEffect
        if (target.samples.isEmpty() && target.sampleCount > 0) {
            SessionRepository.loadSessionSamplesAsync(target.id)
        }
    }

    fun resolveSamplesForExport(session: DriveTestSession?): DriveTestSession? {
        if (session == null) return null
        if (session.samples.isNotEmpty() || session.sampleCount == 0) return session
        return SessionRepository.ensureSessionSamplesLoaded(session.id) ?: session
    }

    val cellSiteCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val csvText = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                val parsed = CellSiteRepository.importCsvAndSync(csvText, sourceLabel = "Android Sessions")
                if (parsed.error != null || parsed.sites.isEmpty()) {
                    Toast.makeText(
                        context,
                        parsed.error ?: "No valid cell sites found in CSV.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    kmzExportOptions = kmzExportOptions.copy(cellSites = parsed.sites)
                    Toast.makeText(
                        context,
                        "Loaded & synced ${parsed.sites.size} cell sectors.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to read Cell Site CSV: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val kmzLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.google-earth.kmz")
    ) { uri ->
        if (uri != null) {
            val session = resolveSamplesForExport(sessionToExportKmz ?: activeSession)
            val samples = session?.samples ?: emptyList()
            if (samples.isEmpty()) {
                Toast.makeText(context, "No samples in this session to export!", Toast.LENGTH_SHORT).show()
                return@rememberLauncherForActivityResult
            }
            try {
                val resolvedOptions = if (kmzExportOptions.cellSites.isEmpty() && sharedCellSites.isNotEmpty()) {
                    kmzExportOptions.copy(cellSites = sharedCellSites)
                } else {
                    kmzExportOptions
                }
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    KmlExporter.exportKmz(samples, os, resolvedOptions)
                }
                Toast.makeText(
                    context,
                    "KMZ (${resolvedOptions.colorMode.label}) exported! (${samples.size} points)",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to export KMZ: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            val session = resolveSamplesForExport(sessionToExportCsv ?: activeSession)
            val samples = session?.samples ?: emptyList()
            if (samples.isEmpty()) {
                Toast.makeText(context, "No samples in this session to export!", Toast.LENGTH_SHORT).show()
                return@rememberLauncherForActivityResult
            }
            try {
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    KmlExporter.exportCsv(samples, os)
                }
                Toast.makeText(context, "CSV exported successfully! (${samples.size} points)", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to export CSV: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            val session = resolveSamplesForExport(sessionToExportPdf ?: activeSession)
            if (session == null || session.samples.isEmpty()) {
                Toast.makeText(context, "No samples to generate PDF report!", Toast.LENGTH_SHORT).show()
                return@rememberLauncherForActivityResult
            }
            try {
                val analytics = RfAnalyticsEngine.analyze(session)
                val aiState = GeminiRfAdvisor.state.value
                val aiReport = if (aiState is GeminiAdvisorState.Success) aiState.report else null
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    PdfReportExporter.exportPdfReport(session, analytics, aiReport, os)
                }
                Toast.makeText(context, "PDF Report exported successfully!", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to export PDF: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val geoJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/geo+json")
    ) { uri ->
        if (uri != null) {
            val session = resolveSamplesForExport(sessionToExportGeoJson ?: activeSession)
            if (session == null || session.samples.isEmpty()) {
                Toast.makeText(context, "No samples to export GeoJSON!", Toast.LENGTH_SHORT).show()
                return@rememberLauncherForActivityResult
            }
            try {
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    GisExporter.exportGeoJson(session, os)
                }
                Toast.makeText(context, "GeoJSON exported successfully!", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to export GeoJSON: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val mapInfoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            val session = resolveSamplesForExport(sessionToExportMapInfo ?: activeSession)
            if (session == null || session.samples.isEmpty()) {
                Toast.makeText(context, "No samples to export MapInfo!", Toast.LENGTH_SHORT).show()
                return@rememberLauncherForActivityResult
            }
            try {
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    GisExporter.exportMapInfoMifMid(session, os)
                }
                Toast.makeText(context, "MapInfo MIF/MID ZIP exported successfully!", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to export MapInfo: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TelemetryDarkBg)
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Screen Header & Action Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Test Sessions & Export",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "Per-Session Log Archive & KMZ / CSV Export",
                    fontSize = 11.sp,
                    color = Color(0xFF94A3B8)
                )
            }
        }

        // Primary NEW SESSION Button
        Button(
            onClick = {
                sessionNameInput = SessionRepository.getDefaultSessionName()
                showNewSessionDialog = true
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("NEW DRIVE TEST SESSION", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }

        // Active Session Card
        Card(
            colors = CardDefaults.cardColors(containerColor = TelemetryCardBg),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, if (isRecording) SignalTier2 else TelemetryCardStroke, RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ACTIVE SESSION",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF94A3B8)
                    )
                    Surface(
                        color = if (isRecording) Color(0xFF991B1B) else Color(0xFF1E293B),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = if (isRecording) "● RECORDING LIVE" else "READY / IDLE",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isRecording) Color.White else Color(0xFF94A3B8),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activeSession?.name ?: "No session started",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    if (activeSession != null) {
                        IconButton(
                            onClick = {
                                sessionToRename = activeSession
                                renameInput = activeSession?.name ?: ""
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Rename",
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                val sampleCount = activeSession?.sampleCount ?: 0
                val avgRsrp = activeSession?.avgRsrp

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "Points: $sampleCount",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFCBD5E1)
                    )
                    Text(
                        text = "Avg: ${avgRsrp?.let { "$it dBm" } ?: "N/A"}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TelemetryCyan
                    )
                    Text(
                        text = "Mode: ${activeSession?.ratLockMode?.name ?: ratLockMode.name}",
                        fontSize = 13.sp,
                        color = Color(0xFF94A3B8)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val session = activeSession
                            if (session == null || session.samples.isEmpty()) {
                                Toast.makeText(context, "No samples to export! Start drive test first.", Toast.LENGTH_SHORT).show()
                            } else {
                                sessionForExportMenu = session
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("EXPORT DATA...", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            val session = activeSession
                            if (session == null || session.samples.isEmpty()) {
                                Toast.makeText(context, "No samples to analyze! Start drive test first.", Toast.LENGTH_SHORT).show()
                            } else {
                                SessionRepository.selectSessionForMap(session)
                                onNavigateToAnalytics?.invoke()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("AI", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        // Completed Sessions Header
        val completedSessions = allSessions.filter { it.id != activeSession?.id || !it.isRecording }
        Text(
            text = "SAVED SESSIONS (${completedSessions.size})",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF94A3B8)
        )

        if (completedSessions.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, TelemetryCardStroke, RoundedCornerShape(12.dp))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "No saved drive test sessions yet.",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF94A3B8)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Tap 'NEW DRIVE TEST SESSION' or 'START' on Dashboard to begin recording.",
                        fontSize = 12.sp,
                        color = Color(0xFF64748B)
                    )
                }
            }
        } else {
            completedSessions.forEach { session ->
                SessionItemCard(
                    session = session,
                    cloudStatus = sessionStatuses[session.id] ?: CloudUploadStatus.NONE,
                    onExport = {
                        sessionForExportMenu = session
                    },
                    onViewMap = {
                        SessionRepository.selectSessionForMap(session)
                        onNavigateToMap?.invoke()
                        Toast.makeText(context, "Selected ${session.name} on Route Map", Toast.LENGTH_SHORT).show()
                    },
                    onAnalyze = {
                        SessionRepository.selectSessionForMap(session)
                        onNavigateToAnalytics?.invoke()
                    },
                    onRename = {
                        sessionToRename = session
                        renameInput = session.name
                    },
                    onDelete = {
                        sessionToDelete = session
                    }
                )
            }
        }

        // NEW SESSION DIALOG
        if (showNewSessionDialog) {
            AlertDialog(
                onDismissRequest = { showNewSessionDialog = false },
                title = { Text("New Drive Test Session", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "ระบุชื่อเซสชันใหม่:",
                            fontSize = 13.sp,
                            color = Color(0xFFCBD5E1)
                        )
                        OutlinedTextField(
                            value = sessionNameInput,
                            onValueChange = { sessionNameInput = it },
                            singleLine = true,
                            placeholder = { Text(SessionRepository.getDefaultSessionName(), color = Color(0xFF64748B)) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = TelemetryCyan,
                                unfocusedBorderColor = Color(0xFF334155),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = Color(0xFF0F172A),
                                unfocusedContainerColor = Color(0xFF0F172A)
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val finalName = sessionNameInput.ifBlank { SessionRepository.getDefaultSessionName() }
                            DriveTestForegroundService.newSession(
                                context = context,
                                sessionName = finalName,
                                lockMode = ratLockMode,
                                cadence = measurementCadence
                            )
                            showNewSessionDialog = false
                            sessionNameInput = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                    ) {
                        Text("START TEST", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showNewSessionDialog = false }) {
                        Text("CANCEL", color = Color(0xFF94A3B8))
                    }
                },
                containerColor = Color(0xFF1E293B)
            )
        }

        // RENAME DIALOG
        sessionToRename?.let { target ->
            AlertDialog(
                onDismissRequest = { sessionToRename = null },
                title = { Text("Rename Session", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = TelemetryCyan,
                            unfocusedBorderColor = Color(0xFF334155),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A)
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (renameInput.isNotBlank()) {
                                SessionRepository.renameSession(target.id, renameInput.trim())
                            }
                            sessionToRename = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB))
                    ) {
                        Text("SAVE", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { sessionToRename = null }) {
                        Text("CANCEL", color = Color(0xFF94A3B8))
                    }
                },
                containerColor = Color(0xFF1E293B)
            )
        }

        // DELETE DIALOG
        sessionToDelete?.let { target ->
            AlertDialog(
                onDismissRequest = { sessionToDelete = null },
                title = { Text("Delete Session?", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "ต้องการลบเซสชัน \"${target.name}\" และข้อมูลพิกัด ${target.sampleCount} จุด ออกอย่างถาวรใช่หรือไม่?",
                        color = Color(0xFFCBD5E1)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            SessionRepository.deleteSession(target.id)
                            sessionToDelete = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                    ) {
                        Text("DELETE", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { sessionToDelete = null }) {
                        Text("CANCEL", color = Color(0xFF94A3B8))
                    }
                },
                containerColor = Color(0xFF1E293B)
            )
        }

        // EXPORT OPTIONS DIALOG
        sessionForExportMenu?.let { session ->
            val cleanName = session.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "drivetest_${session.id}" }
            AlertDialog(
                onDismissRequest = { sessionForExportMenu = null },
                title = {
                    Column {
                        Text("Export Drive Test Data", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${session.name} (${session.sampleCount} samples)",
                            color = TelemetryCyan,
                            fontSize = 12.sp
                        )
                    }
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExportOptionItem(
                            icon = Icons.Default.PictureAsPdf,
                            iconTint = Color(0xFF38BDF8),
                            title = "Site Acceptance PDF Report",
                            description = "Standard A4 Vector, Scorecard, KPI, Map Snapshot, AI & Signatures",
                            onClick = {
                                sessionToExportPdf = session
                                sessionForExportMenu = null
                                pdfLauncher.launch("${cleanName}_${session.id}_acceptance.pdf")
                            }
                        )
                        ExportOptionItem(
                            icon = Icons.Default.Public,
                            iconTint = Color(0xFF14B8A6),
                            title = "Google Earth KMZ",
                            description = "Ground-Clamped Track, RSRP/SINR/Tech Legend & RF Event Layers",
                            onClick = {
                                sessionForKmzOptions = session
                                sessionForExportMenu = null
                            }
                        )
                        ExportOptionItem(
                            icon = Icons.Default.TableChart,
                            iconTint = Color(0xFFF59E0B),
                            title = "Engineering CSV",
                            description = "Full Raw Drive Test Metrics (RSRP, SINR, PCI, GPS) for Excel",
                            onClick = {
                                sessionToExportCsv = session
                                sessionForExportMenu = null
                                csvLauncher.launch("${cleanName}_${session.id}.csv")
                            }
                        )
                        ExportOptionItem(
                            icon = Icons.Default.Map,
                            iconTint = Color(0xFF10B981),
                            title = "GIS GeoJSON (RFC 7946)",
                            description = "Survey Points & Route LineString for QGIS, ArcGIS & Web GIS",
                            onClick = {
                                sessionToExportGeoJson = session
                                sessionForExportMenu = null
                                geoJsonLauncher.launch("${cleanName}_${session.id}.geojson")
                            }
                        )
                        ExportOptionItem(
                            icon = Icons.Default.FolderZip,
                            iconTint = Color(0xFFA855F7),
                            title = "MapInfo Interchange (MIF/MID ZIP)",
                            description = "Packaged ZIP with .mif/.mid for Forsk Atoll & InfoVista Planet",
                            onClick = {
                                sessionToExportMapInfo = session
                                sessionForExportMenu = null
                                mapInfoLauncher.launch("${cleanName}_${session.id}_mapinfo.zip")
                            }
                        )
                        HorizontalDivider(color = Color(0xFF334155), thickness = 0.8.dp)
                        ExportOptionItem(
                            icon = Icons.Default.CloudUpload,
                            iconTint = Color(0xFF38BDF8),
                            title = "Upload All 5 Formats to Google Drive",
                            description = "Bundle KMZ, CSV, GeoJSON, MapInfo & PDF and upload to Cloud now",
                            onClick = {
                                sessionForExportMenu = null
                                Toast.makeText(context, "กำลังเตรียมชุดไฟล์และอัปโหลดขึ้น Google Drive...", Toast.LENGTH_SHORT).show()
                                GoogleDriveAutoUploader.uploadSessionAsync(session) { success, msg ->
                                    scope.launch(Dispatchers.Main) {
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        )
                        ExportOptionItem(
                            icon = Icons.Default.BugReport,
                            iconTint = Color(0xFFFBBF24),
                            title = "Share Diagnostic Log (.diag.jsonl)",
                            description = "Lifecycle, WakeLock, GPS drop counters & Android exit reasons",
                            onClick = {
                                sessionForExportMenu = null
                                val diagFile = SessionDiagnostics.getDiagnosticFile(session.id)
                                if (diagFile == null || !diagFile.exists() || diagFile.length() == 0L) {
                                    Toast.makeText(
                                        context,
                                        "ยังไม่มี Diagnostic Log สำหรับเซสชันนี้ (รองรับตั้งแต่ v1.13.5)",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    try {
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.provider",
                                            diagFile
                                        )
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            putExtra(Intent.EXTRA_SUBJECT, "Drive Test Diagnostics: ${session.name}")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "Share Diagnostic Log")
                                        )
                                    } catch (e: Exception) {
                                        Toast.makeText(
                                            context,
                                            "ไม่สามารถแชร์ Diagnostic Log ได้: ${e.message}",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { sessionForExportMenu = null }) {
                        Text("CANCEL", color = Color(0xFF94A3B8))
                    }
                },
                containerColor = Color(0xFF1E293B)
            )
        }

        // KMZ Color Mode & RF Event Layer Options Dialog
        sessionForKmzOptions?.let { session ->
            val cleanName = session.name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            AlertDialog(
                onDismissRequest = { sessionForKmzOptions = null },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            tint = Color(0xFF14B8A6),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Google Earth KMZ Options",
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 17.sp
                        )
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "COLOR MODE",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RouteColorMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = kmzExportOptions.colorMode == mode,
                                    onClick = {
                                        kmzExportOptions = kmzExportOptions.copy(colorMode = mode)
                                    },
                                    label = {
                                        Text(
                                            text = mode.label,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                )
                            }
                        }

                        Text(
                            text = "RF ANALYSIS LAYERS",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    kmzExportOptions = kmzExportOptions.copy(
                                        includeWeakSignalLayer = !kmzExportOptions.includeWeakSignalLayer
                                    )
                                }
                        ) {
                            Checkbox(
                                checked = kmzExportOptions.includeWeakSignalLayer,
                                onCheckedChange = { checked ->
                                    kmzExportOptions = kmzExportOptions.copy(includeWeakSignalLayer = checked)
                                }
                            )
                            Column {
                                Text(
                                    text = "Weak-Signal Hotspots (< -105 dBm)",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Pin worst sample per contiguous weak zone",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    kmzExportOptions = kmzExportOptions.copy(
                                        includeHandoverLayer = !kmzExportOptions.includeHandoverLayer
                                    )
                                }
                        ) {
                            Checkbox(
                                checked = kmzExportOptions.includeHandoverLayer,
                                onCheckedChange = { checked ->
                                    kmzExportOptions = kmzExportOptions.copy(includeHandoverLayer = checked)
                                }
                            )
                            Column {
                                Text(
                                    text = "PCI Handover Events",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Pin every serving-cell PCI transition",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        HorizontalDivider(color = Color(0xFF334155), thickness = 0.8.dp)
                        Text(
                            text = "CELL SITE / SECTOR OVERLAY",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val activeCellSites = kmzExportOptions.cellSites.ifEmpty { sharedCellSites }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    cellSiteCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (activeCellSites.isEmpty()) {
                                        "Import Cell Sites (.csv)"
                                    } else {
                                        "Sites: ${activeCellSites.size} Sectors (Synced)"
                                    },
                                    fontSize = 12.sp,
                                    color = Color(0xFF38BDF8)
                                )
                            }
                            if (activeCellSites.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        kmzExportOptions = kmzExportOptions.copy(cellSites = emptyList())
                                        CellSiteRepository.clearAndSync(clearCloud = true)
                                    }
                                ) {
                                    Text("CLEAR", fontSize = 11.sp, color = Color(0xFF94A3B8))
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            sessionToExportKmz = session
                            sessionForKmzOptions = null
                            val suffix = if (kmzExportOptions.colorMode == RouteColorMode.RSRP) {
                                ""
                            } else {
                                "_${kmzExportOptions.colorMode.label.lowercase(Locale.US)}"
                            }
                            kmzLauncher.launch("${cleanName}_${session.id}$suffix.kmz")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14B8A6))
                    ) {
                        Text("EXPORT KMZ", color = Color(0xFF0F172A), fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { sessionForKmzOptions = null }) {
                        Text("CANCEL", color = Color(0xFF94A3B8))
                    }
                },
                containerColor = Color(0xFF1E293B)
            )
        }
    }
}

internal fun formatRecoverySummary(rawNote: String?): String {
    if (rawNote.isNullOrBlank()) return "Recovered after unexpected stop"
    return when {
        rawNote.contains("killDueToPackageUpdate", ignoreCase = true) ||
            rawNote.contains("installPackageLI", ignoreCase = true) ->
            "Recovered after app update"
        rawNote.contains("Reconciled", ignoreCase = true) ||
            rawNote.contains("offline queue", ignoreCase = true) ->
            rawNote.substringBefore(" (").trim()
        rawNote.contains("LOW_MEMORY", ignoreCase = true) ||
            rawNote.contains("OOM", ignoreCase = true) ->
            "Recovered after low memory"
        rawNote.contains("USER_REQUESTED", ignoreCase = true) ->
            "Recovered after system stop"
        rawNote.contains("CRASH", ignoreCase = true) ||
            rawNote.contains("EXCEPTION", ignoreCase = true) ->
            "Recovered after unexpected crash"
        else -> rawNote.substringBefore(" (").trim().ifBlank { "Recovered after unexpected stop" }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionItemCard(
    session: DriveTestSession,
    cloudStatus: CloudUploadStatus = CloudUploadStatus.NONE,
    onExport: () -> Unit,
    onViewMap: () -> Unit,
    onAnalyze: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val dateStr = remember(session.startTime) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(session.startTime))
    }

    val durationStr = remember(session.startTime, session.endTime, session.lastSampleTime, session.samples.size) {
        val effectiveEnd = session.endTime
            ?: session.lastSampleTime
            ?: session.samples.lastOrNull()?.timestamp
            ?: session.startTime
        val durationMs = maxOf(0L, effectiveEnd - session.startTime)
        val seconds = (durationMs / 1000) % 60
        val minutes = (durationMs / (1000 * 60)) % 60
        val hours = durationMs / (1000 * 60 * 60)
        if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m ${seconds}s"
    }

    var showRecoveryDetails by remember(session.id) { mutableStateOf(false) }
    val recoverySummary = remember(session.recoveryNote) { formatRecoverySummary(session.recoveryNote) }
    val hasRawRecoveryDetails = !session.recoveryNote.isNullOrBlank() && session.recoveryNote != recoverySummary

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, TelemetryCardStroke, RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header Row: Name/Date/Recovery & 48dp Top-Aligned Action Icons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "$dateStr • Duration: $durationStr",
                        fontSize = 11.sp,
                        color = Color(0xFF94A3B8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (session.recoveredFromCrash) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = recoverySummary,
                                fontSize = 11.sp,
                                color = Color(0xFFFBBF24),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (hasRawRecoveryDetails) {
                                Text(
                                    text = if (showRecoveryDetails) "Hide" else "Details",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TelemetryCyan,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .clickable { showRecoveryDetails = !showRecoveryDetails }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.Top) {
                    IconButton(onClick = onRename, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Rename",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (session.recoveredFromCrash && showRecoveryDetails && !session.recoveryNote.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = Color(0xFF090E17),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = session.recoveryNote,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFCBD5E1),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Badges FlowRow + Non-wrapping Right-Aligned Avg Stat
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = Color(0xFF1E293B),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = session.ratLockMode.name.replace("_", " "),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TelemetryCyan,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }

                    Surface(
                        color = Color(0xFF1E293B),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = session.cadence.label,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFBBF24),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }

                    Text(
                        text = "${session.sampleCount} samples",
                        fontSize = 11.sp,
                        color = Color(0xFFCBD5E1),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )

                    if (session.recoveredFromCrash) {
                        Surface(
                            color = Color(0xFF78350F),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "RECOVERED",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFDE68A),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (cloudStatus != CloudUploadStatus.NONE) {
                        Surface(
                            color = when (cloudStatus) {
                                CloudUploadStatus.UPLOADED -> Color(0xFF065F46)
                                CloudUploadStatus.UPLOADING -> Color(0xFF0369A1)
                                CloudUploadStatus.PENDING_WIFI -> Color(0xFF78350F)
                                CloudUploadStatus.FAILED -> Color(0xFF7F1D1D)
                                else -> Color.Transparent
                            },
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = when (cloudStatus) {
                                    CloudUploadStatus.UPLOADED -> "UPLOADED"
                                    CloudUploadStatus.UPLOADING -> "UPLOADING..."
                                    CloudUploadStatus.PENDING_WIFI -> "WAITING WI-FI"
                                    CloudUploadStatus.FAILED -> "FAILED"
                                    else -> ""
                                },
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = when (cloudStatus) {
                                    CloudUploadStatus.UPLOADED -> Color(0xFFA7F3D0)
                                    CloudUploadStatus.UPLOADING -> Color(0xFFBAE6FD)
                                    CloudUploadStatus.PENDING_WIFI -> Color(0xFFFDE68A)
                                    CloudUploadStatus.FAILED -> Color(0xFFFCA5A5)
                                    else -> Color.White
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                session.avgRsrp?.let { rsrp ->
                    val avgLabel = if (session.isDualSimLogging) "SIM1 Avg: $rsrp dBm" else "Avg: $rsrp dBm"
                    Text(
                        text = avgLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = getRsrpColor(rsrp),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.wrapContentWidth()
                    )
                }
            }

            // Dual-SIM Benchmark Summary (SIM 1 vs SIM 2)
            if (session.isDualSimLogging) {
                val comparison = dualSimBenchmarkComparison(session)
                if (comparison.hasData) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val showSinrRow = comparison.sim1Sinr != null || comparison.sim2Sinr != null
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Sim2Tier2.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "DUAL-SIM BENCHMARK",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Sim2Tier1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            val (winnerText, winnerColor) = when (comparison.winner) {
                                1 -> "WINNER: SIM 1" to SignalTier1
                                2 -> "WINNER: SIM 2" to Sim2Tier1
                                else -> "TIE / N/A" to Color(0xFF94A3B8)
                            }
                            Surface(
                                color = winnerColor.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = winnerText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = winnerColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = comparison.sim1Label,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFCBD5E1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "RSRP ${comparison.sim1Rsrp?.let { "$it dBm" } ?: "N/A"}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = getRsrpColor(comparison.sim1Rsrp),
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (showSinrRow) {
                                    Text(
                                        text = "SINR ${comparison.sim1Sinr?.let { String.format(Locale.US, "%.1f dB", it) } ?: "N/A"}",
                                        fontSize = 11.sp,
                                        color = if (comparison.sim1Sinr != null) Color(0xFFCBD5E1) else Color(0xFF64748B),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = comparison.sim2Label,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Sim2Tier1,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "RSRP ${comparison.sim2Rsrp?.let { "$it dBm" } ?: "N/A"}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = sim2RsrpColor(comparison.sim2Rsrp),
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (showSinrRow) {
                                    Text(
                                        text = "SINR ${comparison.sim2Sinr?.let { String.format(Locale.US, "%.1f dB", it) } ?: "N/A"}",
                                        fontSize = 11.sp,
                                        color = if (comparison.sim2Sinr != null) Color(0xFFCBD5E1) else Color(0xFF64748B),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = Color(0xFF1E293B),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                val rsrpDeltaFormatted = comparison.rsrpDeltaDb?.let {
                                    String.format(Locale.US, "%+d dB", it)
                                } ?: "N/A"
                                Text(
                                    text = "RSRP Δ $rsrpDeltaFormatted · SIM1 − SIM2",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFCBD5E1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                            if (showSinrRow) {
                                Surface(
                                    color = Color(0xFF1E293B),
                                    shape = RoundedCornerShape(4.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    val sinrDeltaFormatted = comparison.sinrDeltaDb?.let {
                                        String.format(Locale.US, "%+.1f dB", it)
                                    } ?: "N/A"
                                    Text(
                                        text = "SINR Δ $sinrDeltaFormatted · SIM1 − SIM2",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (comparison.sinrDeltaDb != null) Color(0xFFCBD5E1) else Color(0xFF64748B),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Action Buttons: equal height >= 48dp, WCAG AA contrast, single-line labels
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onExport,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF0F766E),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "EXPORT",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onViewMap,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF60A5FA)),
                    border = BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(0.95f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "MAP",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onAnalyze,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF818CF8)),
                    border = BorderStroke(1.dp, Color(0xFF818CF8).copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "AI",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportOptionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color(0xFF0F172A),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color(0xFF334155)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = iconTint.copy(alpha = 0.15f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(description, color = Color(0xFF94A3B8), fontSize = 10.sp, lineHeight = 13.sp)
            }
        }
    }
}
