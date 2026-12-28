@echo off
setlocal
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
java -Dfile.encoding=UTF-8 -jar "%JAR%" %*
