@echo off
setlocal
call "%~dp0tv-config.bat"
"%TV_ADB%" -s "%TV_SERIAL%" install -r "%~dp0..\android-tv\app\build\outputs\apk\debug\app-debug.apk"
