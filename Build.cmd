@echo off
setlocal
cd /d "%~dp0"
set "CHATROOM_JAVA=C:\Program Files\Java\jdk-22\bin"
set "SQLITE_JAR=lib\sqlite-jdbc-3.54.1.0.jar"

if not exist "%CHATROOM_JAVA%\javac.exe" (
    echo Java 22 JDK was not found. Update CHATROOM_JAVA in this file.
    pause
    exit /b 1
)
if not exist "%SQLITE_JAR%" (
    echo Missing %SQLITE_JAR%.
    pause
    exit /b 1
)

if exist "build\classes" rmdir /s /q "build\classes"
mkdir "build\classes"

"%CHATROOM_JAVA%\javac.exe" -encoding UTF-8 -cp "%SQLITE_JAR%" -d "build\classes" src\*.java
if errorlevel 1 (
    echo Compilation failed.
    pause
    exit /b 1
)

if not exist "build\classes\web" mkdir "build\classes\web"
xcopy /E /I /Y "src\web\*" "build\classes\web" >nul
if errorlevel 1 (
    echo Copying the web client failed.
    pause
    exit /b 1
)

"%CHATROOM_JAVA%\jar.exe" --create --file "build\Server.jar" --manifest "src\META-INF\MANIFEST.MF" -C "build\classes" .
if errorlevel 1 exit /b 1
"%CHATROOM_JAVA%\jar.exe" --create --file "build\Client.jar" --main-class Client -C "build\classes" .
if errorlevel 1 exit /b 1

if not exist "out\artifacts\lib" mkdir "out\artifacts\lib"
copy /y "build\Server.jar" "out\artifacts\Server.jar" >nul
copy /y "build\Client.jar" "out\artifacts\Client.jar" >nul
copy /y "%SQLITE_JAR%" "out\artifacts\lib\sqlite-jdbc-3.54.1.0.jar" >nul

echo Built out\artifacts\Server.jar and out\artifacts\Client.jar
echo The server needs out\artifacts\lib\sqlite-jdbc-3.54.1.0.jar next to it.
