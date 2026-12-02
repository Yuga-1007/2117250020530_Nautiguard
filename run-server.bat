@echo off
title NAUTIGUARD server
rem Starts the NAUTIGUARD Java backend (HTTP 5050, discovery 5051, RMI 1099, MySQL).
rem Build the project in Eclipse first (it compiles into java\NautiGuard\bin).
cd /d "%~dp0java\NautiGuard"
"C:\Program Files\Java\jdk-17\bin\java.exe" -cp "bin;lib\mysql-connector-j-8.4.0.jar" com.nautiguard.app.ServerMain
pause
