# Android TV launcher

Build for the MiTV-AXSO0 (dangal), Android 9/API 28, 32-bit ARMv7, 720p and roughly 991 MiB RAM. Prefer native views, bounded allocations and on-demand work. Keep diagnostics and proprietary APKs in references/ read-only and local.

Use runtime TV Input Framework discovery. On this firmware the DroidLogic driver registers HDMI 1–3 as HW5–HW7, AV as HW1 and combined tuner as HW16. Discover what is registered on each device. The vendor service runs with privileges unavailable to ordinary apps. Avoid the vendor TvSettingsActivity and HdmiExtendSetupActivity, which have crashed in prior diagnostics. Test physical inputs from the app itself.

Explicitly launch debug builds through ADB. Ask before changing HOME, disabling packages, rebooting or changing persistent system settings. Preserve FLauncher and the currently resolved Google launcher as recovery options. Keep the project free of ads, accounts and cloud dependencies. Verify hardware compatibility and performance on the TV before declaring support.
