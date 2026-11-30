package com.nsr.evdashboard.data.parser

import com.nsr.evdashboard.domain.model.TelemetryFrame

/**
 * Converts a [TelemetryFrame] back into the ESP32 JSON payload format (Requirement 26).
 */
interface TelemetrySerializer {
    /** Returns compact JSON in the same format as the ESP32 payload (Requirement 26.1). */
    fun serialize(frame: TelemetryFrame): String
}

/**
 * Produces compact JSON with a fixed key order and no whitespace, e.g.
 * `{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0}`.
 *
 * All fields are integers, so no escaping is needed and the output is built directly.
 */
class TelemetrySerializerImpl : TelemetrySerializer {
    override fun serialize(frame: TelemetryFrame): String = buildString(64) {
        append("{\"spd\":").append(frame.spd)
        append(",\"rpm\":").append(frame.rpm)
        append(",\"fuel\":").append(frame.fuel)
        append(",\"left\":").append(frame.left)
        append(",\"right\":").append(frame.right)
        append(",\"hb\":").append(frame.hb)
        append('}')
    }
}
