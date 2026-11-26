package com.paketinstaller.app

import com.android.bundle.Commands.BuildApksResult
import com.android.bundle.Devices.DeviceSpec
import com.android.tools.build.bundletool.device.ApkMatcher
import com.google.protobuf.CodedInputStream
import java.util.Locale

fun chooseBundleApks(tableBytes: ByteArray, sdk: Int, device: DeviceProfile, features: List<String>): List<String> {
    val input = CodedInputStream.newInstance(tableBytes).apply { setRecursionLimit(48) }
    val table = BuildApksResult.parseFrom(input)
    val spec = DeviceSpec.newBuilder()
        .setSdkVersion(sdk)
        .setScreenDensity(device.density)
        .addAllSupportedAbis(device.abis)
        .addAllSupportedLocales(device.locales.map(Locale::toLanguageTag))
        .addAllDeviceFeatures(features)
        .build()
    return ApkMatcher(spec).getMatchingApks(table).map { it.path.toString() }.distinct()
}
