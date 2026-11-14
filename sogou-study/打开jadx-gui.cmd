@echo off
@rem 双击打开 jadx-gui，并直接加载搜狗输入法 APK
@rem 用全路径写死 JAVA_HOME，避免依赖系统环境变量
setlocal
set "JAVA_HOME=E:\AndroidDev\jdk17"
set "PATH=%JAVA_HOME%\bin;%PATH%"
cd /d "%~dp0"

if not exist "%JAVA_HOME%\bin\javaw.exe" (
  echo [ERROR] 没找到 JDK: %JAVA_HOME%
  echo 请把本文件里的 JAVA_HOME 改成你自己的 JDK 17 路径。
  pause
  exit /b 1
)

if not exist "apk\sogou-20.20.0.apk" (
  echo [ERROR] 没找到 apk\sogou-20.20.0.apk
  pause
  exit /b 1
)

echo 正在启动 jadx-gui（首次加载大 APK 需要几十秒）...
start "" "%JAVA_HOME%\bin\javaw.exe" ^
  -Xmx4g ^
  --add-opens=java.base/java.lang=ALL-UNNAMED ^
  -Dsun.java2d.noddraw=true ^
  -cp "%~dp0tools\jadx\lib\jadx-1.5.6-all.jar" ^
  jadx.gui.JadxGUI "%~dp0apk\sogou-20.20.0.apk"

endlocal
