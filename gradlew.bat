@echo off

REM ##########################################################################
REM
REM  Gradle start up script for Windows
REM
REM ##########################################################################

REM Set the app home directory
set APP_HOME=%~dp0

REM Determine the Java command to use to start the JVM.
if not "%JAVA_HOME%"=="" (
    set JAVA_EXE="%JAVA_HOME%\bin\java.exe"
) else (
    set JAVA_EXE=java
)

REM Set the classpath to include the gradle wrapper jar
set CLASSPATH=%APP_HOME%gradle\wrapper\gradle-wrapper.jar

REM Execute Gradle
%JAVA_EXE% %JAVA_OPTS% %GRADLE_OPTS% -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*