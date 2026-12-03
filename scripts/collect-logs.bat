@echo off
setlocal
call "%~dp0tv-config.bat"
"%TV_ADB%" -s "%TV_SERIAL%" logcat -d -s AndroidRuntime LauncherInput ActivityTaskManager ActivityManager
