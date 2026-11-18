@echo off
cd /d "%~dp0"
if not exist "target\smart-parking-1.0.0.jar" (
    where mvn >nul 2>nul
    if %errorlevel%==0 (
        call mvn -q package
    ) else if exist "C:\Program Files\NetBeans-24\netbeans\java\maven\bin\mvn.cmd" (
        call "C:\Program Files\NetBeans-24\netbeans\java\maven\bin\mvn.cmd" -q package
    ) else (
        echo Khong tim thay target\smart-parking-1.0.0.jar. Hay chay "mvn clean package" truoc.
        pause
        exit /b 1
    )
)
start "" javaw -jar "target\smart-parking-1.0.0.jar" --demo
