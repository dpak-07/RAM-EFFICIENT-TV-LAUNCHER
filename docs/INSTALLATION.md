# Development installation

1. Install JDK 17, Gradle 8.9, Android SDK platform 35 and build-tools 34.0.0. Local tools in the ignored .tools directory are detected by the build script.
2. Run `scripts\connect-tv.bat` and confirm the intended TV appears in ADB.
3. Run `scripts\update-tv.bat` to build, install and explicitly open Home. Use `scripts\launch-tv.bat` to reopen it.
4. Return to your existing Home with the physical Home key.

The app advertises a Home activity. Use the default-launcher script with its explicit confirmation argument only when you intend to switch. See [recovery](RECOVERY.md).
