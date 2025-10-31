@echo off
echo ========================================
echo Installing System Scope JARs to Local Maven Repository
echo ========================================
echo.

REM Avaya JTAPI SDK
echo [1/17] Installing ecsjtapi.jar...
call mvn install:install-file -Dfile=lib/ecsjtapia.jar -DgroupId=com.avaya -DartifactId=ecsjtapi -Dversion=1.0 -Dpackaging=jar
if errorlevel 1 goto error

REM Servlet API
echo [2/17] Installing servlet-api...
call mvn install:install-file -Dfile=lib/servlet-api-2.5-6.1.1.jar -DgroupId=javax.servlet -DartifactId=servlet-api -Dversion=2.5 -Dpackaging=jar
if errorlevel 1 goto error

REM DMCC SDK - API
echo [3/17] Installing DMCC API...
call mvn install:install-file -Dfile=dmcc-lib/api.jar -DgroupId=com.avaya.dmcc -DartifactId=api -Dversion=7.1 -Dpackaging=jar
if errorlevel 1 goto error

REM DMCC SDK - Client Media Stack
echo [4/17] Installing client-media-stack...
call mvn install:install-file -Dfile=dmcc-lib/client-media-stack.jar -DgroupId=com.avaya.dmcc -DartifactId=client-media-stack -Dversion=7.1 -Dpackaging=jar
if errorlevel 1 goto error

REM Avaya Common
echo [5/17] Installing avaya-common...
call mvn install:install-file -Dfile=dmcc-lib/avaya-common.jar -DgroupId=com.avaya -DartifactId=avaya-common -Dversion=1.0 -Dpackaging=jar
if errorlevel 1 goto error

REM Avaya Common Logging
echo [6/17] Installing avaya-common-logging...
call mvn install:install-file -Dfile=dmcc-lib/avaya-common-logging-0.0.4.jar -DgroupId=com.avaya -DartifactId=avaya-common-logging -Dversion=0.0.4 -Dpackaging=jar
if errorlevel 1 goto error

REM Commons Logging
echo [7/17] Installing commons-logging...
call mvn install:install-file -Dfile=dmcc-lib/commons-logging.jar -DgroupId=commons-logging -DartifactId=commons-logging -Dversion=1.2 -Dpackaging=jar
if errorlevel 1 goto error

REM Avaya Castor Override
echo [8/17] Installing avaya-castor-override...
call mvn install:install-file -Dfile=dmcc-lib/avaya-castor-override.jar -DgroupId=com.avaya -DartifactId=avaya-castor-override -Dversion=1.0 -Dpackaging=jar
if errorlevel 1 goto error

REM Castor XML
echo [9/17] Installing castor-xml...
call mvn install:install-file -Dfile=dmcc-lib/castor-1.0-xml.jar -DgroupId=org.codehaus.castor -DartifactId=castor-xml -Dversion=1.0 -Dpackaging=jar
if errorlevel 1 goto error

REM Proxy
echo [10/17] Installing proxy...
call mvn install:install-file -Dfile=dmcc-lib/proxy.jar -DgroupId=com.avaya -DartifactId=proxy -Dversion=1.0 -Dpackaging=jar
if errorlevel 1 goto error

REM Xerces
echo [11/17] Installing xerces...
call mvn install:install-file -Dfile=dmcc-lib/xerces-J_2.9.1.jar -DgroupId=xerces -DartifactId=xercesImpl -Dversion=2.9.1 -Dpackaging=jar
if errorlevel 1 goto error

REM JavaMail
echo [12/17] Installing mail...
call mvn install:install-file -Dfile=dmcc-lib/mail.jar -DgroupId=javax.mail -DartifactId=mail -Dversion=1.4 -Dpackaging=jar
if errorlevel 1 goto error

REM Activation
echo [13/17] Installing activation...
call mvn install:install-file -Dfile=dmcc-lib/activation.jar -DgroupId=javax.activation -DartifactId=activation -Dversion=1.1 -Dpackaging=jar
if errorlevel 1 goto error

REM Azure Speech SDK
echo [14/17] Installing azure-speech-sdk...
call mvn install:install-file -Dfile=dmcc-lib/azure-speech-sdk.jar -DgroupId=com.microsoft.cognitiveservices.speech -DartifactId=client-sdk -Dversion=1.38.0 -Dpackaging=jar
if errorlevel 1 goto error

REM Note: We are NOT installing the Log4j JARs from lib/ and dmcc-lib/
REM because Spring Boot already manages Log4j2 dependencies properly
echo.
echo [15-17] Skipping Log4j JARs - using Spring Boot managed versions
echo.

echo ========================================
echo SUCCESS! All JARs installed to local Maven repository
echo Location: %USERPROFILE%\.m2\repository
echo ========================================
goto end

:error
echo.
echo ========================================
echo ERROR: Installation failed!
echo ========================================
exit /b 1

:end
