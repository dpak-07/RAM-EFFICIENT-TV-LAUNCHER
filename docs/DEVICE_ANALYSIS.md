# Mi TV analysis

Wireless ADB identified the Xiaomi MiTV-AXSO0 (dangal), Android 9/API 28, Amlogic Cortex-A53 (CPU part 0xd03), a 32-bit armeabi-v7a runtime, 1,014,724 kB reported RAM, 1280 × 720 at 213 dpi and 1.3 GB available on the 4.4 GB data partition.

The diagnostics include registered HDMI 1–3 (HW5–HW7), AV1 (HW1), and combined analog/digital tuner (HW16). HDMI and AV were listed in standby and the tuner was listed connected. The archived CEC dump reports CEC disabled. The USB and audio dumps describe the stock subsystems. A connected USB storage device and live HDMI/AV signals need separate verification.

Android Build Tools aapt decoded DroidLogicTvInput.apk's binary manifest. The APK declares system shared UID, vendor control permissions and TV input services protected by BIND_TV_INPUT. It declares additional HDMI4 and auxiliary service classes. Runtime registration determines which rows the launcher presents. The archive contains ARMv7 JNI libraries for tuner EPG scanning, subtitles and fonts. The launcher accesses registered inputs through the Android framework. Archived crash logs identify vendor settings shortcuts that are unsuitable for direct launch.

The media codec text dump is empty. The codec XML declares Amlogic AVC, HEVC, VP9 and MPEG-2 decoders. The media recorder dump had no active client. Actual playback and decoder selection require a playback test.

Package Manager currently resolves HOME to Google Home, with FLauncher also available and PatchWall disabled. It reports Leanback shortcuts for YouTube, NetMirror, Play Store, the Xiaomi media explorer and Xiaomi screen mirroring.
