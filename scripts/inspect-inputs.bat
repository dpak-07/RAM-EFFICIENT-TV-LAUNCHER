@echo off
setlocal
call "%~dp0tv-config.bat"
"%TV_ADB%" -s "%TV_SERIAL%" shell dumpsys tv_input
