@echo off
rem Opens the NAUTIGUARD Swing dashboard (the server must be running: run-server.bat).
cd /d "%~dp0java\NautiGuard"
start "" "C:\Program Files\Java\jdk-17\bin\javaw.exe" -cp "bin" com.nautiguard.dashboard.DashboardMain
