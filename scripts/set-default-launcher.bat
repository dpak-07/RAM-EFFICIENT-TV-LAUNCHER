@echo off
setlocal
call "%~dp0tv-config.bat"
if /i not "%~1"=="--confirm" (echo Pass --confirm to change the default Home activity. & exit /b 2)
"%TV_ADB%" -s "%TV_SERIAL%" shell cmd package set-home-activity --user 0 local.smarttv.launcher/.MainActivity
