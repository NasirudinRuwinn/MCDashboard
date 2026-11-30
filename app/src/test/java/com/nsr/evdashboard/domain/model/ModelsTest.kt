package com.nsr.evdashboard.domain.model

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class ModelsTest : FunSpec({

    test("MANUAL_KARBU default RPM config is 12000 / 9500 / 9000") {
        VehicleMode.MANUAL_KARBU.defaultRpmConfig() shouldBe
            RpmConfig(rpmMax = 12000, redlineRpm = 9500, shiftRpm = 9000)
    }

    test("DIGITAL_EV default RPM config is 8000 / 7000 / 6500") {
        VehicleMode.DIGITAL_EV.defaultRpmConfig() shouldBe
            RpmConfig(rpmMax = 8000, redlineRpm = 7000, shiftRpm = 6500)
    }

    test("SettingsState defaults match the MANUAL_KARBU default RPM config") {
        val s = SettingsState()
        RpmConfig(s.rpmMax, s.redlineRpm, s.shiftRpm) shouldBe s.vehicleMode.defaultRpmConfig()
    }

    test("TelemetryFrame.isValid accepts range bounds and rejects values outside them") {
        TelemetryFrame.ZERO.isValid() shouldBe true
        TelemetryFrame(300, 20000, 100, 1, 1, 1).isValid() shouldBe true
        TelemetryFrame(301, 0, 0, 0, 0, 0).isValid() shouldBe false
        TelemetryFrame(0, -1, 0, 0, 0, 0).isValid() shouldBe false
        TelemetryFrame(0, 0, 101, 0, 0, 0).isValid() shouldBe false
        TelemetryFrame(0, 0, 0, 2, 0, 0).isValid() shouldBe false
    }
})
