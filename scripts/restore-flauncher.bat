@echo off
setlocal
call "%~dp0tv-config.bat"
if /i not "%~1"=="--confirm" (echo Pass --confirm to restore FLauncher. & exit /b 2)
"%TV_ADB%" -s "%TV_SERIAL%" shell pm enable --user 0 me.efesser.flauncher || exit /b 1
"%TV_ADB%" -s "%TV_SERIAL%" shell cmd package set-home-activity --user 0 me.efesser.flauncher/.MainActivity || exit /b 1
"%TV_ADB%" -s "%TV_SERIAL%" shell input keyevent 3
