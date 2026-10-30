@echo off
setlocal EnableExtensions
set GRADLE_VERSION=8.14.6
set GRADLE_HOME=%USERPROFILE%\.aks-gradle\gradle-%GRADLE_VERSION%
set GRADLE_ZIP=%USERPROFILE%\.aks-gradle\gradle-%GRADLE_VERSION%-bin.zip
if not exist "%GRADLE_HOME%\bin\gradle.bat" (
  if not exist "%USERPROFILE%\.aks-gradle" mkdir "%USERPROFILE%\.aks-gradle"
  echo Downloading Gradle %GRADLE_VERSION% once...
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; $u='https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip'; Invoke-WebRequest $u -OutFile '%GRADLE_ZIP%'; $expected='7988ed071b2a07900e2ec715fca15c6ab72bce6db433af301fa7fa7e9407bd24'; $actual=(Get-FileHash '%GRADLE_ZIP%' -Algorithm SHA256).Hash.ToLowerInvariant(); if ($expected -ne $actual) { Remove-Item '%GRADLE_ZIP%' -Force; throw 'Gradle checksum verification failed.' }; Expand-Archive -Force '%GRADLE_ZIP%' '%USERPROFILE%\.aks-gradle'"
  if errorlevel 1 exit /b 1
)
call "%GRADLE_HOME%\bin\gradle.bat" %*
