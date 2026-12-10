@echo off
setlocal EnableDelayedExpansion
chcp 65001 >nul
cd /d "%~dp0"

echo ============================================================
echo   DungeonSync - Compilacao e Execucao - Windows / Faculdade
echo ============================================================
echo.

:: 1. Verifica o Java
where java >nul 2>&1
if errorlevel 1 (
    echo [ERRO] Java nao encontrado no PATH.
    echo Verifique onde o JDK esta instalado na maquina da faculdade e ajuste JAVA_HOME.
    pause
    exit /b 1
)
for /f "tokens=*" %%v in ('java -version 2^>^&1 ^| findstr /i "version"') do echo [OK] %%v

:: 2. Localiza a pasta do Apache ZooKeeper
set "ZK_DIR="
if exist "C:\temp\apache-zookeeper-3.9.7-bin\bin\zkServer.cmd" set "ZK_DIR=C:\temp\apache-zookeeper-3.9.7-bin"
if exist "C:\apache-zookeeper-3.9.7-bin\bin\zkServer.cmd" set "ZK_DIR=C:\apache-zookeeper-3.9.7-bin"
if exist "%USERPROFILE%\apache-zookeeper-3.9.7-bin\bin\zkServer.cmd" set "ZK_DIR=%USERPROFILE%\apache-zookeeper-3.9.7-bin"
if exist "%~dp0apache-zookeeper-3.9.7-bin\bin\zkServer.cmd" set "ZK_DIR=%~dp0apache-zookeeper-3.9.7-bin"

if defined ZK_DIR (
    echo [OK] ZooKeeper encontrado em: !ZK_DIR!
    if not exist "!ZK_DIR!\conf\zoo.cfg" (
        echo [INFO] Criando zoo.cfg padrao sem AdminServer na porta 8080...
        > "!ZK_DIR!\conf\zoo.cfg" echo tickTime=2000
        >> "!ZK_DIR!\conf\zoo.cfg" echo initLimit=10
        >> "!ZK_DIR!\conf\zoo.cfg" echo syncLimit=5
        >> "!ZK_DIR!\conf\zoo.cfg" echo dataDir=C:/temp/zookeeper-data
        >> "!ZK_DIR!\conf\zoo.cfg" echo clientPort=2181
        >> "!ZK_DIR!\conf\zoo.cfg" echo clientPortAddress=127.0.0.1
        >> "!ZK_DIR!\conf\zoo.cfg" echo admin.enableServer=false
    )
    netstat -ano | findstr ":2181 " >nul
    if errorlevel 1 (
        echo [INFO] Iniciando servidor ZooKeeper em nova janela...
        start "ZooKeeper Server" cmd /k "cd /d "!ZK_DIR!\bin" && zkServer.cmd"
        timeout /t 4 /nobreak >nul
    ) else (
        echo [OK] ZooKeeper ja esta escutando na porta 2181.
    )
) else (
    echo [AVISO] Pasta do ZooKeeper nao encontrada automaticamente.
    echo         Certifique-se de que o zkServer.cmd ja esteja rodando na porta 2181.
)

if not exist "target\classes" mkdir "target\classes"
if exist "target\classes\logback.xml" del /q "target\classes\logback.xml"

echo.
echo Escolha a forma de compilacao:
echo   [1] Via Maven Wrapper - mvnw.cmd
echo   [2] Somente com o JDK local - javac puro offline, sem Logback
set "MODO_COMP=2"
set /p "MODO_COMP=Digite 1 ou 2 [padrao 2]: "

if "%MODO_COMP%"=="1" goto COMPILAR_MAVEN
goto COMPILAR_JDK

:COMPILAR_MAVEN
echo.
echo [1/3] Compilando projeto principal via Maven Wrapper...
call .\mvnw.cmd -q compile dependency:build-classpath -Dmdep.outputFile=target\cp.txt
if errorlevel 1 (
    echo [ERRO] Falha ao compilar com mvnw.cmd. Tente a opcao 2 - JDK local.
    pause
    exit /b 1
)
set /p MAVEN_CP=<target\cp.txt
set "FULL_CP=target\classes;!MAVEN_CP!"
goto COMPILAR_TESTE

:COMPILAR_JDK
echo.
echo [1/3] Montando classpath limpo sem Logback a partir dos JARs do ZooKeeper...
set "LIB_BASE="
if defined ZK_DIR (
    if exist "!ZK_DIR!\lib\zookeeper-3.9.7.jar" set "LIB_BASE=!ZK_DIR!\lib"
)
if not defined LIB_BASE (
    if exist "lib\zookeeper-3.9.7.jar" set "LIB_BASE=lib"
)
if not defined LIB_BASE (
    echo [ERRO] Nao foi possivel localizar os .jar do ZooKeeper em "!ZK_DIR!\lib" nem em ".\lib".
    pause
    exit /b 1
)

set "ZK_JARS="
for %%J in ("!LIB_BASE!\*.jar") do (
    echo %%~nxJ | findstr /i "logback" >nul
    if errorlevel 1 (
        if defined ZK_JARS (
            set "ZK_JARS=!ZK_JARS!;%%~fJ"
        ) else (
            set "ZK_JARS=%%~fJ"
        )
    )
)

where javac >nul 2>&1
if errorlevel 1 (
    echo [ERRO] Compilador javac nao encontrado! Esta maquina possui apenas JRE sem JDK.
    pause
    exit /b 1
)

echo [OK] Classpath limpo montado sem Logback.
echo [1/3] Compilando fontes Java principais com javac...
javac -encoding UTF-8 -d target\classes -cp "!ZK_JARS!" src\main\java\dungeonsync\*.java
if errorlevel 1 (
    echo [ERRO] Falha na compilacao com javac.
    pause
    exit /b 1
)
set "FULL_CP=target\classes;!ZK_JARS!"
goto COMPILAR_TESTE

:COMPILAR_TESTE
echo [2/3] Compilando classes de teste ao vivo - Observador e TesteAoVivoWindows...
javac -encoding UTF-8 -d target\classes -cp "!FULL_CP!" teste-ao-vivo\Observador.java teste-ao-vivo\TesteAoVivoWindows.java
if errorlevel 1 (
    echo [ERRO] Falha ao compilar TesteAoVivoWindows.java.
    pause
    exit /b 1
)

echo.
echo Escolha o modo de execucao:
echo   [1] Teste automatizado completo com painel web - http://127.0.0.1:8765/
echo   [2] Abrir 3 janelas manuais de jogadores - Ana, Bruno e Carla
set "OPCAO=1"
set /p "OPCAO=Digite 1 ou 2 [padrao 1]: "

set "JAVA_OPTS=-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8"

if "%OPCAO%"=="2" goto EXECUTAR_MANUAL
goto EXECUTAR_AUTO

:EXECUTAR_MANUAL
echo [3/3] Abrindo 3 terminais manuais...
start "Jogador 1 - Ana" cmd /k "java %JAVA_OPTS% -cp "!FULL_CP!" dungeonsync.Main"
start "Jogador 2 - Bruno" cmd /k "java %JAVA_OPTS% -cp "!FULL_CP!" dungeonsync.Main"
start "Jogador 3 - Carla" cmd /k "java %JAVA_OPTS% -cp "!FULL_CP!" dungeonsync.Main"
goto FIM

:EXECUTAR_AUTO
echo [3/3] Executando suite completa ao vivo...
java %JAVA_OPTS% -cp "!FULL_CP!" TesteAoVivoWindows

:FIM
endlocal