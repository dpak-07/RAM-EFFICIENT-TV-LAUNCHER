@echo off
setlocal
call "%~dp0tv-config.bat"
"%TV_ADB%" connect "%TV_SERIAL%"
