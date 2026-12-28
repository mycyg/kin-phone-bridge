package dev.kinbridge.telemetry

import android.media.AudioDeviceInfo
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceStateCollectorTest {
    @Test
    fun noBtOutputsOrBuiltInSpeakerOnlyReturnsFalse() {
        assertEquals(
            false to null,
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = emptyList(),
                includeName = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            ),
        )

        val nonBtOutputs = listOf(
            AudioOutputDevice(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, "Mock Phone"),
            AudioOutputDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Mock Phone"),
            AudioOutputDevice(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, "Mock Wired"),
            AudioOutputDevice(AudioDeviceInfo.TYPE_USB_HEADSET, "Mock USB Audio"),
        )
        assertEquals(
            false to null,
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = nonBtOutputs,
                includeName = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            ),
        )
    }

    @Test
    fun scoOnlySmartwatchHfpReturnsFalse() {
        val scoOnly = listOf(
            AudioOutputDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Mock Phone"),
            AudioOutputDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Mock Watch"),
        )

        assertEquals(
            false to null,
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = scoOnly,
                includeName = true,
                sdkInt = Build.VERSION_CODES.R,
            ),
        )
        assertEquals(
            false to null,
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = scoOnly,
                includeName = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            ),
        )
    }

    @Test
    fun a2dpConnectedRespectsIncludeNameAndTrimsWhitespace() {
        val outputs = listOf(
            AudioOutputDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Mock Phone"),
            AudioOutputDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Mock Watch"),
            AudioOutputDevice(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "  Mock Headphones  "),
        )

        assertEquals(
            true to "Mock Headphones",
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = outputs,
                includeName = true,
                sdkInt = Build.VERSION_CODES.R,
            ),
        )
        assertEquals(
            true to null,
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = outputs,
                includeName = false,
                sdkInt = Build.VERSION_CODES.R,
            ),
        )
    }

    @Test
    fun bleHeadsetBleSpeakerAndHearingAidMatchOnApi31PlusOnly() {
        val cases = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET to "Mock BLE Headset",
            AudioDeviceInfo.TYPE_BLE_SPEAKER to "Mock BLE Speaker",
            AudioDeviceInfo.TYPE_HEARING_AID to "Mock Hearing Aid",
        )

        for ((deviceType, label) in cases) {
            val outputs = listOf(AudioOutputDevice(deviceType, label))

            assertEquals(
                true to label,
                DeviceStateCollector.resolveConnectedBtAudio(
                    outputs = outputs,
                    includeName = true,
                    sdkInt = Build.VERSION_CODES.S,
                ),
            )
            assertEquals(
                true to null,
                DeviceStateCollector.resolveConnectedBtAudio(
                    outputs = outputs,
                    includeName = false,
                    sdkInt = Build.VERSION_CODES.S,
                ),
            )
            assertEquals(
                false to null,
                DeviceStateCollector.resolveConnectedBtAudio(
                    outputs = outputs,
                    includeName = true,
                    sdkInt = Build.VERSION_CODES.R,
                ),
            )
        }
    }

    @Test
    fun blankOrNullProductNameReturnsConnectedWithNullName() {
        for (rawName in listOf(null, "", "   \t\n ")) {
            assertEquals(
                true to null,
                DeviceStateCollector.resolveConnectedBtAudio(
                    outputs = listOf(AudioOutputDevice(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, rawName)),
                    includeName = true,
                    sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                ),
            )
        }
    }

    @Test
    fun multipleOutputsPreferA2dpAndBleHeadsetOverSpeakerAndHearingAid() {
        assertEquals(
            true to "Mock Headphones",
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = listOf(
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Mock Watch"),
                    AudioOutputDevice(AudioDeviceInfo.TYPE_HEARING_AID, "Mock Hearing Aid"),
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLE_SPEAKER, "Mock BLE Speaker"),
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLE_HEADSET, "Mock BLE Headset"),
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Mock Headphones"),
                ),
                includeName = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            ),
        )

        assertEquals(
            true to "Mock BLE Headset",
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = listOf(
                    AudioOutputDevice(AudioDeviceInfo.TYPE_HEARING_AID, "Mock Hearing Aid"),
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLE_SPEAKER, "Mock BLE Speaker"),
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLE_HEADSET, "Mock BLE Headset"),
                ),
                includeName = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            ),
        )

        assertEquals(
            true to "Mock BLE Speaker",
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = listOf(
                    AudioOutputDevice(AudioDeviceInfo.TYPE_HEARING_AID, "Mock Hearing Aid"),
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLE_SPEAKER, "Mock BLE Speaker"),
                ),
                includeName = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            ),
        )

        assertEquals(
            true to "Mock Headphones",
            DeviceStateCollector.resolveConnectedBtAudio(
                outputs = listOf(
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "   "),
                    AudioOutputDevice(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Mock Headphones"),
                ),
                includeName = true,
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            ),
        )
    }
}
