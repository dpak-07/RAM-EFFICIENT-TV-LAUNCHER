@echo off
setlocal
call "%~dp0tv-config.bat"
"%TV_ADB%" -s "%TV_SERIAL%" shell am start -W -n local.smarttv.launcher/.MainActivity
