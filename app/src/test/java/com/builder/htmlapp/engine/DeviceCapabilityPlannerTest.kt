package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceCapabilityPlannerTest {
    @Test fun adaptsOfflineVoiceToTheCurrentPhoneBudget() {
        assertEquals(1, DeviceCapabilityPlanner.ttsThreads(DeviceCapabilityPlanner.Snapshot(4, 500, 3000)))
        assertEquals(2, DeviceCapabilityPlanner.ttsThreads(DeviceCapabilityPlanner.Snapshot(6, 1200, 6000)))
        assertEquals(4, DeviceCapabilityPlanner.ttsThreads(DeviceCapabilityPlanner.Snapshot(8, 3000, 12000)))
    }

    @Test fun backsOffWhenThermalOrLowRamSignalsArePresent() {
        assertEquals(1, DeviceCapabilityPlanner.ttsThreads(DeviceCapabilityPlanner.Snapshot(8, 3000, 12000, thermalStatus = 3)))
        assertEquals(1, DeviceCapabilityPlanner.ttsThreads(DeviceCapabilityPlanner.Snapshot(8, 3000, 12000, lowRamDevice = true)))
    }

    @Test fun exposesConservativeCapabilityTier() {
        assertEquals(DeviceCapabilityPlanner.Tier.BASIC, DeviceCapabilityPlanner.tier(DeviceCapabilityPlanner.Snapshot(4, 500, 3000)))
        assertEquals(DeviceCapabilityPlanner.Tier.HIGH, DeviceCapabilityPlanner.tier(DeviceCapabilityPlanner.Snapshot(8, 3000, 12000)))
    }

    @Test fun screenUsingAgentsRemainSerializedOnPowerfulDevices() {
        assertEquals(1, DeviceCapabilityPlanner.uiAgentLimit(20, DeviceCapabilityPlanner.Snapshot(16, 12000, 24000)))
        assertEquals(0, DeviceCapabilityPlanner.uiAgentLimit(0, DeviceCapabilityPlanner.Snapshot(16, 12000, 24000)))
    }
}
