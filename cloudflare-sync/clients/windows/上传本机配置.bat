@echo off
title 上传本机配置（本机 -> 云端）
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0sync.ps1" -Push
echo.
pause
