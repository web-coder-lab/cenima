@echo off
setlocal
cd /d "%~dp0\.."
where node >nul 2>nul || (echo Node.js 20.12 or newer is required.& pause & exit /b 1)
where npm >nul 2>nul || (echo npm was not found. Install Node.js from https://nodejs.org/.& pause & exit /b 1)
if not exist .env (
  copy .env.example .env >nul
  echo Created .env from .env.example.
  echo Edit .env and set DATABASE_URL, OWNER_PASSWORD, and STREAM_SIGNING_SECRET, then run this file again.
  start notepad .env
  pause
  exit /b 1
)
if not exist node_modules (
  echo Installing Cenima server packages...
  call npm install --no-audit --no-fund || (pause & exit /b 1)
)
call npm run verify || (pause & exit /b 1)
echo Starting Cenima at http://localhost:3000
call npm start
pause
