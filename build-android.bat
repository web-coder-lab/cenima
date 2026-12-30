@echo off
if "%SERVER_URL%"=="" (
  echo Set SERVER_URL to the deployed Cenima HTTPS URL before building.
  exit /b 2
)
if /I not "%SERVER_URL:~0,8%"=="https://" (
  echo SERVER_URL must use HTTPS.
  exit /b 2
)
cd /d "%~dp0android"
gradle :app:assembleDebug -PserverUrl=%SERVER_URL%
if errorlevel 1 exit /b %errorlevel%
echo APK: app\build\outputs\apk\debug\app-debug.apk
