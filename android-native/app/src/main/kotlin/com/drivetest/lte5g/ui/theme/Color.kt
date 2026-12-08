/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.drivetest.lte5g.ui.theme

import androidx.compose.ui.graphics.Color

// Dark Telemetry Theme Colors
val TelemetryDarkBg = Color(0xFF0B101B)
val TelemetryCardBg = Color(0xFF131C2E)
val TelemetryCardStroke = Color(0xFF22324D)
val TelemetryCyan = Color(0xFF06B6D4)
val TelemetryBlue = Color(0xFF3B82F6)

// Canonical 3GPP / ITU-R RSRP Signal Tier Colors (synchronized with NOC Dashboard & KMZ/PDF exports)
val SignalTier1 = Color(0xFF10B981) // >= -85 dBm (Excellent)
val SignalTier2 = Color(0xFF22C55E) // -85 to -95 dBm (Good)
val SignalTier3 = Color(0xFFEAB308) // -95 to -105 dBm (Fair)
val SignalTier4 = Color(0xFFF97316) // -105 to -115 dBm (Poor)
val SignalTier5 = Color(0xFFEF4444) // < -115 dBm (Bad / Coverage Hole)

// Light Colors
val primaryLight = Color(0xFF00506E)
val primaryContainerLight = Color(0xFF23759B)
val secondaryLight = Color(0xFF486271)
val tertiaryLight = Color(0xFF613A73)

// Dark Colors
val primaryDark = Color(0xFF87CFF9)
val primaryContainerDark = Color(0xFF005C7D)
val secondaryDark = Color(0xFFB0CADC)
val tertiaryDark = Color(0xFFE6B5F8)

// SIM 2 Tier Colors (mirrors the KMZ dual-SIM export palette)
val Sim2Tier1 = Color(0xFF38BDF8) // >= -85 dBm (Excellent)
val Sim2Tier2 = Color(0xFF818CF8) // -85 to -95 dBm (Good)
val Sim2Tier3 = Color(0xFFA78BFA) // -95 to -105 dBm (Fair)
val Sim2Tier4 = Color(0xFFE879F9) // -105 to -115 dBm (Poor)
val Sim2Tier5 = Color(0xFFF472B6) // < -115 dBm (Bad)

// Speed Tier Colors (slow to fast ramp)
val SpeedTier1 = Color(0xFF22D3EE) // < 20 km/h
val SpeedTier2 = Color(0xFF34D399) // 20 to 40 km/h
val SpeedTier3 = Color(0xFFFACC15) // 40 to 60 km/h
val SpeedTier4 = Color(0xFFFB923C) // 60 to 80 km/h
val SpeedTier5 = Color(0xFFEF4444) // >= 80 km/h

// Radio Access Technology Colors
val TechNrSa = Color(0xFF10B981)
val TechNrNsa = Color(0xFF06B6D4)
val TechLte = Color(0xFF3B82F6)
val TechUnknown = Color(0xFF64748B)
