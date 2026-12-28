@echo off
setlocal
chcp 65001 >nul 2>&1
set "SCRIPT_DIR=%~dp0"
if exist "%SCRIPT_DIR%kiln-all.jar" (
  set "JAR=%SCRIPT_DIR%kiln-all.jar"
) else (
  for %%F in ("%SCRIPT_DIR%..\build\libs\kiln-*-all.jar") do set "JAR=%%~fF"
)
if not defined JAR (
  echo kiln: executable fat JAR not found. Run gradlew.bat build first. 1>&2
  exit /b 1
)
if defined JAVA_HOME (
  if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_BIN=%JAVA_HOME%\bin\java.exe"
)
if not defined JAVA_BIN (
  where java >nul 2>&1 && set "JAVA_BIN=java"
)
if not defined JAVA_BIN (
  echo kiln: Java 17+ runtime not found. Install Temurin 17 or set JAVA_HOME. 1>&2
  exit /b 1
)
"%JAVA_BIN%" -Dfile.encoding=UTF-8 -jar "%JAR%" %*
