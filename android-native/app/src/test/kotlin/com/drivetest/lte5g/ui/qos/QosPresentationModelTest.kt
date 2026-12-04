package com.drivetest.lte5g.ui.qos

import com.drivetest.lte5g.qos.ActiveQosEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class QosPresentationModelTest {

    @Test
    fun metricStatusEvaluators_matchThresholds() {
        assertEquals(QosMetricStatus.GOOD, evaluateDlStatus(50.0))
        assertEquals(QosMetricStatus.FAIR, evaluateDlStatus(25.0))
        assertEquals(QosMetricStatus.POOR, evaluateDlStatus(8.0))
        assertEquals(QosMetricStatus.NONE, evaluateDlStatus(null))

        assertEquals(QosMetricStatus.GOOD, evaluateUlStatus(20.0))
        assertEquals(QosMetricStatus.FAIR, evaluateUlStatus(10.0))
        assertEquals(QosMetricStatus.POOR, evaluateUlStatus(2.0))
        assertEquals(QosMetricStatus.NONE, evaluateUlStatus(Double.NaN))

        assertEquals(QosMetricStatus.GOOD, evaluatePingStatus(25.0))
        assertEquals(QosMetricStatus.FAIR, evaluatePingStatus(55.0))
        assertEquals(QosMetricStatus.POOR, evaluatePingStatus(110.0))
        assertEquals(QosMetricStatus.NONE, evaluatePingStatus(null))
    }

    @Test
    fun evaluateDataCapProgress_startsAtZeroAndWarnsNearCap() {
        val mb = ActiveQosEngine.BYTES_PER_MB
        val zero = evaluateDataCapProgress(0L, 100)
        assertEquals(0f, zero.fraction, 0.0001f)
        assertEquals(0, zero.percent)
        assertEquals(QosDataCapLevel.NORMAL, zero.level)

        val near = evaluateDataCapProgress(82L * mb, 100)
        assertEquals(0.82f, near.fraction, 0.01f)
        assertEquals(82, near.percent)
        assertEquals(QosDataCapLevel.WARNING, near.level)

        val reached = evaluateDataCapProgress(100L * mb, 100)
        assertEquals(1f, reached.fraction, 0.0001f)
        assertEquals(100, reached.percent)
        assertEquals(QosDataCapLevel.REACHED, reached.level)

        val forced = evaluateDataCapProgress(50L * mb, 100, capReachedFlag = true)
        assertEquals(1f, forced.fraction, 0.0001f)
        assertEquals(100, forced.percent)
        assertEquals(QosDataCapLevel.REACHED, forced.level)
    }

    @Test
    fun hasUnsavedQosUrlChanges_ignoresNormalizedEquivalents() {
        assertFalse(hasUnsavedQosUrlChanges("https://drivetest-noc.workers.dev/", "https://drivetest-noc.workers.dev"))
        assertFalse(hasUnsavedQosUrlChanges("  https://drivetest-noc.workers.dev  ", "https://drivetest-noc.workers.dev"))
        assertTrue(hasUnsavedQosUrlChanges("https://other.workers.dev", "https://drivetest-noc.workers.dev"))
        assertTrue(hasUnsavedQosUrlChanges("", "https://drivetest-noc.workers.dev"))
    }

    @Test
    fun formatQosTimestamp_handlesNullZeroAndValidEpoch() {
        assertNull(formatQosTimestamp(null, Locale.US))
        assertNull(formatQosTimestamp(0L, Locale.US))
        assertNotNull(formatQosTimestamp(1_700_000_000_000L, Locale.US))
    }
}
