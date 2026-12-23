@echo off
rem PlugPort - a small serial port library for Java, with plug and unplug detection.
rem Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
rem Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
setlocal
cd /d "%~dp0"

if not defined JAVA_HOME goto nojava
if not exist "%JAVA_HOME%\include\jni.h" goto nojava
if not exist dll mkdir dll

where cl >nul 2>nul
if not errorlevel 1 goto msvc

set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
if not exist "%VSWHERE%" goto trygcc
for /f "usebackq delims=" %%i in (`"%VSWHERE%" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do set "VSDIR=%%i"
if not defined VSDIR goto trygcc
call "%VSDIR%\VC\Auxiliary\Build\vcvars64.bat" >nul

:msvc
cl /nologo /W4 /O2 /MT /LD native\serial.c /I"%JAVA_HOME%\include" /I"%JAVA_HOME%\include\win32" /Fe:dll\plugport.dll /Fo:dll\serial.obj /link cfgmgr32.lib setupapi.lib advapi32.lib
if errorlevel 1 goto failed
del dll\serial.obj dll\plugport.lib dll\plugport.exp 2>nul
goto done

:trygcc
where gcc >nul 2>nul
if errorlevel 1 goto nocompiler
gcc -m64 -O2 -Wall -Wextra -shared -static-libgcc -I"%JAVA_HOME%\include" -I"%JAVA_HOME%\include\win32" native\serial.c -o dll\plugport.dll -lcfgmgr32 -lsetupapi -ladvapi32
if errorlevel 1 goto failed

:done
echo Built dll\plugport.dll
pause
exit /b 0

:nojava
echo Set JAVA_HOME to your 64-bit JDK folder.
goto failed
:nocompiler
echo No compiler found. Install Visual Studio Build Tools (C++) or MinGW-w64.
:failed
echo Build failed.
pause
exit /b 1
