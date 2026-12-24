package com.fskeyboard.ime.feixue

import android.system.Os

/**
 * ONNX Runtime 1.31 reports to Microsoft unless it is told not to: device ids, the phone's model and what
 * it runs. This keyboard does not send that. Its `docs/Privacy.md` names [SWITCH] as the way to stop the
 * uploader, the events and the device id for the whole process, when it is set before the library loads.
 *
 * The manifest also removes `ai.onnxruntime.TelemetryInitializer`, which would load the library and read the
 * device ids before any code of ours runs. Without it the library has nothing to send with on Android.
 */
internal object OnnxReports {
    const val SWITCH = "ORT_DISABLE_TELEMETRY"

    /** Call before the first `OrtEnvironment`, which loads the library. */
    fun turnOff(set: (String, String) -> Unit = { name, value -> Os.setenv(name, value, true) }) = set(SWITCH, "1")
}
