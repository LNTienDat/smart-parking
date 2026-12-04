@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE="
if defined JAVA_HOME call :try_java "%JAVA_HOME%\bin\java.exe"
for /d %%D in ("%ProgramFiles%\Java\jdk*" "%ProgramFiles%\Eclipse Adoptium\jdk*" "%ProgramFiles%\Microsoft\jdk*") do call :try_java "%%~fD\bin\java.exe"
for /f "delims=" %%J in ('where java.exe 2^>nul') do call :try_java "%%J"
if not defined JAVA_EXE (
    echo Can JDK 17 tro len. Hay cai JDK hoac dat JAVA_HOME den thu muc JDK.
    pause
    exit /b 1
)
if "%~1"=="--check-java" (
    echo JDK ready: "%JAVA_EXE%"
    exit /b 0
)
set "JAR=target\smart-parking-1.0.2.jar"
if exist "%JAR%" goto run
for %%J in ("%JAVA_EXE%") do for %%D in ("%%~dpJ..") do set "JAVA_HOME=%%~fD"
set "MAVEN_CMD="
if exist ".tools\apache-maven-3.10.2\bin\mvn.cmd" set "MAVEN_CMD=%CD%\.tools\apache-maven-3.10.2\bin\mvn.cmd"
for /f "delims=" %%M in ('where mvn.cmd 2^>nul') do if not defined MAVEN_CMD set "MAVEN_CMD=%%M"
for /d %%N in ("%ProgramFiles%\NetBeans-*") do if not defined MAVEN_CMD if exist "%%~fN\netbeans\java\maven\bin\mvn.cmd" set "MAVEN_CMD=%%~fN\netbeans\java\maven\bin\mvn.cmd"
if not defined MAVEN_CMD (
    echo Khong tim thay %JAR%. Giai nen day du ban phat hanh hoac build bang Maven.
    pause
    exit /b 1
)
call "%MAVEN_CMD%" package
if errorlevel 1 goto failed
if not exist "%JAR%" goto failed
:run
"%JAVA_EXE%" -jar "%JAR%" %*
if errorlevel 1 goto failed
exit /b 0
:failed
echo Khong the build hoac chay ung dung. Xem thong bao loi phia tren.
pause
exit /b 1

:try_java
if defined JAVA_EXE exit /b 0
if not exist "%~1" exit /b 0
set "JAVA_VERSION="
for /f "tokens=3" %%V in ('^""%~1" -version 2^>^&1 ^| findstr /i "version"^"') do if not defined JAVA_VERSION set "JAVA_VERSION=%%~V"
if not defined JAVA_VERSION exit /b 0
for /f "tokens=1 delims=." %%V in ("%JAVA_VERSION%") do set "JAVA_MAJOR=%%V"
if "%JAVA_MAJOR%"=="1" exit /b 0
if %JAVA_MAJOR% LSS 17 exit /b 0
set "JAVA_EXE=%~1"
exit /b 0
