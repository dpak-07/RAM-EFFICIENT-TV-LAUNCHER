@echo off
call "%~dp0build-tv.bat" || exit /b 1
call "%~dp0install-tv.bat" || exit /b 1
call "%~dp0launch-tv.bat"
