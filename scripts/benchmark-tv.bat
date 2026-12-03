@echo off
setlocal
call "%~dp0tv-config.bat"
"%TV_ADB%" -s "%TV_SERIAL%" shell am start -S -W -n local.smarttv.launcher/.MainActivity || exit /b 1
"%TV_ADB%" -s "%TV_SERIAL%" shell dumpsys meminfo local.smarttv.launcher
