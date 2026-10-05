package io.github.minortex.floatpick.ocr

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device smoke test for the QNN path.
 *
 * [qnnInitializesOnMatchingDevice] actually loads the native engine and creates
 * the HTP context, but only on a device whose arch matches the installed flavor;
 * otherwise it is skipped (not passed) so a mismatch cannot look like success.
 *
 * Run on an SM8750 (v79) device with:
 *   ./gradlew :app:connectedV79DebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class QnnSmokeTest {

    @Test
    fun qnnInitializesOnMatchingDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val info = OcrHardware.info()
        val support = OcrHardware.support()
        Log.i(TAG, "htpArch=${info.htpArch} deviceArch=${info.deviceArch} support=$support ids=${info.identifiers}")

        assumeTrue(
            "installed flavor ${info.htpArch} does not match this device (arch=${info.deviceArch})",
            support == OcrHardware.OcrSupport.SUPPORTED,
        )

        // Real test: dlopen QNN, load the per-arch context binary, create the HTP
        // context and retrieve all graphs. A native crash would fail the run.
        QnnOcrEngine(ctx).use { }
    }

    @Test
    fun gateClassificationIsConsistent() {
        val info = OcrHardware.info()
        when (OcrHardware.support()) {
            OcrHardware.OcrSupport.SUPPORTED ->
                assertTrue("SUPPORTED implies deviceArch == htpArch", info.deviceArch == info.htpArch)
            OcrHardware.OcrSupport.WRONG_FLAVOR ->
                assertTrue("WRONG_FLAVOR implies a known, different arch", info.deviceArch != null && info.deviceArch != info.htpArch)
            OcrHardware.OcrSupport.UNKNOWN_DEVICE ->
                assertTrue("UNKNOWN_DEVICE implies no detected arch", info.deviceArch == null)
        }
    }

    private companion object {
        const val TAG = "FloatPickQnnTest"
    }
}
