@echo off

REM ##########################################################################
REM
REM  Gradle start up script for Windows
REM
REM ##########################################################################

REM Determine the Java command to use to start the JVM.
if not "%JAVA_HOME%"=="" set JAVA_EXE="%JAVA_HOME%\bin\java.exe"
if "%JAVA_EXE%"=="" set JAVA_EXE=java

REM Execute Gradle
%JAVA_EXE% %JAVA_OPTS% %GRADLE_OPTS% -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*