@echo off
setlocal
if not defined JAVA_HOME for /d %%J in ("%~dp0..\.tools\jdk-*") do set "JAVA_HOME=%%~fJ"
if not defined ANDROID_HOME if exist "%~dp0..\.tools\sdk\platforms" set "ANDROID_HOME=%~dp0..\.tools\sdk"
set "TV_GRADLE=%~dp0..\android-tv\gradlew.bat"
if not exist "%TV_GRADLE%" set "TV_GRADLE=%~dp0..\.tools\gradle-8.9\bin\gradle.bat"
if not exist "%TV_GRADLE%" set "TV_GRADLE=gradle.bat"
call "%TV_GRADLE%" -p "%~dp0..\android-tv" assembleDebug
