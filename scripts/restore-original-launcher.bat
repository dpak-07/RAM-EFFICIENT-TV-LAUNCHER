@echo off
setlocal
call "%~dp0tv-config.bat"
if /i not "%~1"=="--confirm" (echo Pass --confirm to restore Google Home. & exit /b 2)
"%TV_ADB%" -s "%TV_SERIAL%" shell pm enable --user 0 com.google.android.tvlauncher || exit /b 1
"%TV_ADB%" -s "%TV_SERIAL%" shell cmd package set-home-activity --user 0 com.google.android.tvlauncher/.MainActivity || exit /b 1
"%TV_ADB%" -s "%TV_SERIAL%" shell input keyevent 3
