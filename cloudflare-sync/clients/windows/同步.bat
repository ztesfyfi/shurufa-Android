@echo off
title RIME 配置同步（云端 -> 本机）
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0sync.ps1"
echo.
pause
