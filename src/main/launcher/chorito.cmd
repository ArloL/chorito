@echo off
rem Prepended to the shaded jar. Every path must end in `exit /b`: cmd must
rem never read past the last line into the zip data.
setlocal
where /q mise
if errorlevel 1 goto withoutmise
mise exec java@temurin-25 -- java -jar "%~f0" %*
exit /b %errorlevel%
:withoutmise
java -jar "%~f0" %*
exit /b %errorlevel%
