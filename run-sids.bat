@echo off
setlocal EnableExtensions
title SIDS - Service Manager

rem ============================================================================
rem  SIDS Project Launcher & Service Manager
rem  - Shows interactive menu (press 0-9)
rem  - Opens services as tabs in the same Windows Terminal window
rem  - Starts all services unconditionally on [1] and opens http://localhost:5174
rem  - Logs menu activity and all service output under .\logs\
rem ============================================================================

set "ROOT_DIR=%~dp0"
if "%ROOT_DIR:~-1%"=="\" set "ROOT_DIR=%ROOT_DIR:~0,-1%"
cd /d "%ROOT_DIR%"

set "LOG_DIR=%ROOT_DIR%\logs"
if not exist "%LOG_DIR%" mkdir "%LOG_DIR%"
set "LAUNCHER_LOG=%LOG_DIR%\launcher.log"

if /i "%~1"=="_exec" goto :exec_dispatch

call :log "INFO" "============================================================"
call :log "INFO" "Launcher session started by %USERNAME% on %COMPUTERNAME%"
call :log "INFO" "Workspace: %ROOT_DIR%"

:main_menu
cls
echo.
echo ============================================================================
echo   SIDS - Simplified Smart Insect Identification ^(Service Manager^)
echo ============================================================================
echo   Workspace : %ROOT_DIR%
echo   Logs Dir  : %LOG_DIR%
echo ----------------------------------------------------------------------------
echo   [1] Start ALL Services        ^(New Tabs: AI + Core API + Web + Browser^)
echo   [2] Start PostgreSQL Database ^(Docker - Port 5432^)
echo   [3] Start AI Service          ^(New Tab - Port 8000^)
echo   [4] Start Core API            ^(New Tab - Port 8080^)
echo   [5] Start Web Frontend        ^(New Tab - Port 5174 + Browser^)
echo ----------------------------------------------------------------------------
echo   [6] Check Service Status ^& Health
echo   [7] Run Tests ^& Checks        ^(Contracts / AI / API / Web^)
echo   [8] View Logs                 ^(Launcher ^& Service Logs^)
echo   [9] Stop All Services         ^(Ports 5174, 8080, 8000 ^& Docker DB^)
echo   [M] Import Colab Model        ^(Downloads/artifacts .pt -^> Manifest^)
echo ----------------------------------------------------------------------------
echo   [0] Exit
echo ============================================================================
echo.
choice /C 123456789M0 /N /M "Press a menu key [0-9 or M]: "
set "PICK=%ERRORLEVEL%"

if "%PICK%"=="11" goto :exit_launcher
if "%PICK%"=="10" goto :menu_import_model
if "%PICK%"=="9"  goto :menu_stop_all
if "%PICK%"=="8"  goto :menu_logs
if "%PICK%"=="7"  goto :menu_tests
if "%PICK%"=="6"  goto :menu_status
if "%PICK%"=="5"  goto :menu_start_web
if "%PICK%"=="4"  goto :menu_start_api
if "%PICK%"=="3"  goto :menu_start_ai
if "%PICK%"=="2"  goto :menu_start_db
if "%PICK%"=="1"  goto :menu_start_all
goto :main_menu

rem ============================================================================
rem  [1] Start ALL Services (unconditional, tabs in same terminal + browser)
rem ============================================================================
:menu_start_all
call :log "MENU" "User selected [1] Start ALL Services"
echo.
echo [*] Starting ALL SIDS services in tabs...
call :ensure_env
call :start_db_internal
call :launch_ai_tab
call :launch_api_tab
call :launch_web_tab "wait-api"

echo.
echo [+] Launch sequence completed:
echo     - Web Frontend : http://localhost:5174
echo     - Core API     : http://localhost:8080
echo     - AI Service   : http://localhost:8000
echo     - Logs Folder  : %LOG_DIR%
call :log "INFO" "Start ALL Services sequence completed"
echo.
pause
goto :main_menu

rem ============================================================================
rem  [2] Start PostgreSQL Database
rem ============================================================================
:menu_start_db
call :log "MENU" "User selected [2] Start PostgreSQL Database"
echo.
call :ensure_env
call :start_db_internal
echo.
pause
goto :main_menu

rem ============================================================================
rem  [3] Start AI Service
rem ============================================================================
:menu_start_ai
call :log "MENU" "User selected [3] Start AI Service"
echo.
call :ensure_env
call :launch_ai_tab
echo.
pause
goto :main_menu

rem ============================================================================
rem  [4] Start Core API
rem ============================================================================
:menu_start_api
call :log "MENU" "User selected [4] Start Core API"
echo.
call :ensure_env
call :launch_api_tab
echo.
pause
goto :main_menu

rem ============================================================================
rem  [5] Start Web Frontend
rem ============================================================================
:menu_start_web
call :log "MENU" "User selected [5] Start Web Frontend"
echo.
call :launch_web_tab
echo.
pause
goto :main_menu

rem ============================================================================
rem  [6] Check Service Status & Health
rem ============================================================================
:menu_status
call :log "MENU" "User selected [6] Check Service Status & Health"
cls
echo.
echo ============================================================================
echo   SIDS Service Status ^& Health Check
echo ============================================================================
echo.

powershell -NoProfile -ExecutionPolicy Bypass -Command "$ports = @(@{Name='PostgreSQL DB';Port=5432;Url=$null}, @{Name='AI Service';Port=8000;Url='http://127.0.0.1:8000/health'}, @{Name='Core API';Port=8080;Url='http://127.0.0.1:8080/actuator/health'}, @{Name='Web Frontend';Port=5174;Url='http://localhost:5174'}); $lines = @(); foreach($p in $ports){ $listening = $false; try { $c = New-Object System.Net.Sockets.TcpClient; $ar = $c.BeginConnect('localhost',$p.Port,$null,$null); $listening = $ar.AsyncWaitHandle.WaitOne(400,$false) -and $c.Connected; $c.Close() } catch {}; $state = if($listening){'RUNNING'}else{'STOPPED'}; $extra = ''; if($listening -and $p.Url){ try { $r = Invoke-WebRequest -Uri $p.Url -UseBasicParsing -TimeoutSec 2; $extra = 'HTTP ' + $r.StatusCode } catch { $extra = 'HTTP ERR' } }; if($p.Name -eq 'AI Service' -and $listening){ try { $r2 = Invoke-WebRequest -Uri 'http://127.0.0.1:8000/ready' -UseBasicParsing -TimeoutSec 2; $extra += ' | /ready ' + $r2.StatusCode } catch { $extra += ' | /ready 503/ERR' } }; $msg = ('  {0,-16} Port {1,-5} : {2,-8} {3}' -f $p.Name, $p.Port, $state, $extra); Write-Host $msg; $lines += $msg.Trim() }; Write-Host ''; Write-Host '  Docker Container (sids-postgres):'; $d = cmd /c 'docker ps -a --filter name=sids-postgres --format ""  {{.Names}} -> {{.Status}}"" 2>nul'; if($LASTEXITCODE -ne 0){ Write-Host '  Docker daemon unavailable (start Docker Desktop)' } elseif($d){ Write-Host $d } else { Write-Host '  Not created' }; $ts = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss'); Add-Content -LiteralPath $env:LAUNCHER_LOG -Value ('[' + $ts + '] [STATUS] ' + ($lines -join ' ; ')) -Encoding UTF8"

echo.
pause
goto :main_menu

rem ============================================================================
rem  [7] Run Tests & Checks Submenu
rem ============================================================================
:menu_tests
call :log "MENU" "User selected [7] Run Tests & Checks"
:tests_loop
cls
echo.
echo ============================================================================
echo   SIDS Tests ^& Quality Checks  ^(Output logged to logs\tests.log^)
echo ============================================================================
echo   [1] Run All Tests          ^(npm test^)
echo   [2] Contracts Tests        ^(pytest packages/contracts/tests^)
echo   [3] AI Service Tests       ^(pytest services/ai-service/tests^)
echo   [4] Core API Tests         ^(mvnw test - requires Docker^)
echo   [5] Web Unit Tests         ^(npm --prefix apps/web test^)
echo   [6] Full Lint ^& Typecheck  ^(npm run check^)
echo ----------------------------------------------------------------------------
echo   [0] Back to Main Menu
echo ============================================================================
echo.
choice /C 1234560 /N /M "Select test option [0-6]: "
set "TPICK=%ERRORLEVEL%"

if "%TPICK%"=="7" goto :main_menu
if "%TPICK%"=="1" call :run_logged_task "tests.log" "All Tests (npm test)" "npm test"
if "%TPICK%"=="2" call :run_logged_task "tests.log" "Contracts Tests" "python -m pytest packages/contracts/tests"
if "%TPICK%"=="3" call :run_logged_task "tests.log" "AI Service Tests" "python -m pytest services/ai-service/tests"
if "%TPICK%"=="4" call :run_logged_task "tests.log" "Core API Tests" "services\core-api\mvnw.cmd -f services\core-api\pom.xml test"
if "%TPICK%"=="5" call :run_logged_task "tests.log" "Web Unit Tests" "npm --prefix apps/web test"
if "%TPICK%"=="6" call :run_logged_task "tests.log" "Lint and Typecheck (npm run check)" "npm run check"
echo.
pause
goto :tests_loop

rem ============================================================================
rem  [8] View Logs Submenu
rem ============================================================================
:menu_logs
call :log "MENU" "User selected [8] View Logs"
:logs_loop
cls
echo.
echo ============================================================================
echo   SIDS Logs Viewer  ^(Directory: %LOG_DIR%^)
echo ============================================================================
echo   [1] Launcher Audit Log     ^(logs\launcher.log^)
echo   [2] AI Service Log         ^(logs\ai-service.log^)
echo   [3] Core API Log           ^(logs\core-api.log^)
echo   [4] Web Frontend Log       ^(logs\web.log^)
echo   [5] Database Log           ^(logs\db.log^)
echo   [6] Tests ^& Checks Log     ^(logs\tests.log^)
echo   [7] Open Logs Folder in Explorer
echo   [8] Clear All Log Files
echo ----------------------------------------------------------------------------
echo   [0] Back to Main Menu
echo ============================================================================
echo.
choice /C 123456780 /N /M "Select log option [0-8]: "
set "LPICK=%ERRORLEVEL%"

if "%LPICK%"=="9" goto :main_menu
if "%LPICK%"=="1" call :show_log_tail "launcher.log"
if "%LPICK%"=="2" call :show_log_tail "ai-service.log"
if "%LPICK%"=="3" call :show_log_tail "core-api.log"
if "%LPICK%"=="4" call :show_log_tail "web.log"
if "%LPICK%"=="5" call :show_log_tail "db.log"
if "%LPICK%"=="6" call :show_log_tail "tests.log"
if "%LPICK%"=="7" goto :logs_open_dir
if "%LPICK%"=="8" goto :logs_clear_all
goto :logs_loop

:logs_open_dir
call :log "INFO" "Opened logs directory in Explorer"
start "" explorer.exe "%LOG_DIR%"
goto :logs_loop

:logs_clear_all
echo.
choice /C YN /N /M "Are you sure you want to clear all log files? [Y/N]: "
if errorlevel 2 goto :logs_loop
del /q "%LOG_DIR%\*.log" 2>nul
call :log "INFO" "All log files cleared by user"
echo [+] Logs cleared.
pause
goto :logs_loop

rem ============================================================================
rem  [9] Stop All Services
rem ============================================================================
:menu_stop_all
call :log "MENU" "User selected [9] Stop All Services"
echo.
echo [*] Stopping SIDS services on ports 5174, 8080, 8000 and Docker DB...

powershell -NoProfile -ExecutionPolicy Bypass -Command "$ports = @(5174, 8080, 8000); foreach($port in $ports){ $pids = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique; foreach($procId in $pids){ if($procId -gt 0){ try { $p = Get-Process -Id $procId -ErrorAction SilentlyContinue; Stop-Process -Id $procId -Force -ErrorAction Stop; Write-Host ('[+] Stopped PID ' + $procId + ' (' + $p.ProcessName + ') on port ' + $port) } catch { Write-Host ('[!] Failed to stop PID ' + $procId + ' on port ' + $port) } } } }"

docker info >nul 2>&1
if errorlevel 1 goto :stop_no_docker
call :run_logged_task "db.log" "Stop Docker Compose DB" "docker compose --env-file .env -f infra/docker-compose.yml down"
goto :stop_done
:stop_no_docker
echo [!] Docker daemon not running; skipped docker compose down.
call :log "WARN" "Docker daemon not running during Stop All Services"
:stop_done
call :log "INFO" "Stop All Services completed"
echo.
pause
goto :main_menu

rem ============================================================================
rem  [M] Import Colab / Trained Model (.pt -> Manifest)
rem ============================================================================
:menu_import_model
call :log "MENU" "User selected [M] Import Colab Model"
cls
echo.
echo ============================================================================
echo   Import Colab-Trained 22-Class YOLO Model into SIDS Web App
echo ============================================================================
echo.
set "MODEL_CLS_TARGET=models\artifacts\sids_multicrop_cls_v2.pt"
set "DL_CLS_COLAB=%USERPROFILE%\Downloads\sids_multicrop_cls_v2.pt"
set "MODEL_TARGET=models\artifacts\sids-pest-detector-v2.0.0.pt"
set "DL_COLAB=%USERPROFILE%\Downloads\sids_yolov8n_seg_finetuned.pt"
set "DL_COLAB_ALT=%USERPROFILE%\Downloads\sids_distilled_yolo_nano_seg.pt"
set "IMPORT_WEIGHT="

if exist "%DL_CLS_COLAB%" goto :import_cls_copy
if exist "%MODEL_CLS_TARGET%" goto :import_cls_ready
if exist "%DL_COLAB%" goto :import_model_copy_primary
if exist "%DL_COLAB_ALT%" goto :import_model_copy_alt
if exist "%MODEL_TARGET%" goto :import_model_ready
goto :import_model_missing

:import_cls_copy
echo [*] Found "%DL_CLS_COLAB%". Copying to "%MODEL_CLS_TARGET%"...
if not exist "models\artifacts" mkdir "models\artifacts"
copy /Y "%DL_CLS_COLAB%" "%MODEL_CLS_TARGET%" >nul
if errorlevel 1 goto :import_model_copy_err
echo [+] Copied multi-crop classifier to "%MODEL_CLS_TARGET%".
:import_cls_ready
set "IMPORT_WEIGHT=models/artifacts/sids_multicrop_cls_v2.pt"
goto :import_model_run

:import_model_copy_primary
echo [*] Found "%DL_COLAB%". Copying to "%MODEL_TARGET%"...
if not exist "models\artifacts" mkdir "models\artifacts"
copy /Y "%DL_COLAB%" "%MODEL_TARGET%" >nul
if errorlevel 1 goto :import_model_copy_err
echo [+] Copied model weights to "%MODEL_TARGET%".
goto :import_model_ready

:import_model_copy_alt
echo [*] Found "%DL_COLAB_ALT%". Copying to "%MODEL_TARGET%"...
if not exist "models\artifacts" mkdir "models\artifacts"
copy /Y "%DL_COLAB_ALT%" "%MODEL_TARGET%" >nul
if errorlevel 1 goto :import_model_copy_err
echo [+] Copied model weights to "%MODEL_TARGET%".
goto :import_model_ready

:import_model_copy_err
echo [X] Failed to copy "%DL_COLAB%" to "%MODEL_TARGET%".
call :log "ERROR" "Failed copying Colab weights from Downloads"
echo.
pause
goto :main_menu

:import_model_missing
echo [!] Trained Colab weights not found at:
echo     - %MODEL_TARGET%
echo     - %DL_COLAB%
echo.
echo   Steps to generate it on free Google Colab (T4 GPU):
echo     1. Open https://colab.research.google.com/ and upload:
echo        SIDS_AI_Vision_System\colab\01_SIDS_YOLO_FineTuning_and_Distillation_Colab.ipynb
echo     2. Set Runtime -^> T4 GPU and Run all cells.
echo     3. Save downloaded sids_yolov8n_seg_finetuned.pt into Downloads
echo        (or directly as %MODEL_TARGET%), then run [M] again.
echo.
call :log "WARN" "Import Colab Model skipped - weights file not found"
pause
goto :main_menu

:import_model_ready
set "IMPORT_WEIGHT=models/artifacts/sids-pest-detector-v2.0.0.pt"
:import_model_run
call :run_logged_task "tests.log" "Import Colab Model" "python ml/scripts/import_colab_model.py --weights %IMPORT_WEIGHT%"
if errorlevel 1 goto :import_model_err
echo.
echo [+] Manifest updated under models\manifests\
echo [*] Restart services ([9] Stop All -^> [1] Start ALL) to load the new model.
call :log "INFO" "Imported Colab model (%IMPORT_WEIGHT%) into models\manifests"
echo.
pause
goto :main_menu

:import_model_err
echo [X] Failed to import model. Check logs\tests.log for details.
call :log "ERROR" "import_colab_model.py failed"
echo.
pause
goto :main_menu

rem ============================================================================
rem  [0] Exit
rem ============================================================================
:exit_launcher
call :log "MENU" "User selected [0] Exit"
call :log "INFO" "Launcher session ended"
echo.
echo Goodbye!
exit /b 0

rem ============================================================================
rem  Helper Subroutines (no parenthesis blocks around path variables)
rem ============================================================================

:ensure_env
if exist "%ROOT_DIR%\.env" exit /b 0
echo [*] Creating .env via scripts\setup-dev.ps1...
call :log "WARN" ".env missing - running scripts\setup-dev.ps1"
powershell -NoProfile -ExecutionPolicy Bypass -File "scripts\setup-dev.ps1"
if errorlevel 1 goto :ensure_env_err
call :log "INFO" "Created .env via scripts\setup-dev.ps1"
exit /b 0
:ensure_env_err
echo [X] Failed to create .env.
call :log "ERROR" "scripts\setup-dev.ps1 failed"
exit /b 1

:start_db_internal
docker info >nul 2>&1
if not errorlevel 1 goto :db_compose_up
if not exist "C:\Program Files\Docker\Docker\Docker Desktop.exe" goto :db_no_docker
echo [*] Docker daemon is not running. Starting Docker Desktop...
call :log "INFO" "Starting Docker Desktop automatically"
start "" "C:\Program Files\Docker\Docker\Docker Desktop.exe"
echo [*] Waiting for Docker daemon to become ready ^(up to 90s^)...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ok=$false; for($i=0;$i -lt 45;$i++){ cmd /c 'docker info >nul 2>&1'; if($LASTEXITCODE -eq 0){ $ok=$true; break }; Write-Host -NoNewline '.'; Start-Sleep -Seconds 2 }; Write-Host ''; if($ok){ exit 0 }else{ exit 1 }"
if errorlevel 1 goto :db_docker_timeout
call :log "INFO" "Docker daemon is now ready"

:db_compose_up
call :run_logged_task "db.log" "Start PostgreSQL DB" "docker compose --env-file .env -f infra/docker-compose.yml up -d db"
if errorlevel 1 exit /b 1
echo [*] Waiting for PostgreSQL ^(port 5432^) to accept connections...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ok=$false; for($i=0;$i -lt 30;$i++){ cmd /c 'docker exec sids-postgres pg_isready >nul 2>&1'; if($LASTEXITCODE -eq 0){ $ok=$true; break }; Start-Sleep -Seconds 1 }; if($ok){ exit 0 }else{ exit 1 }"
if not errorlevel 1 goto :db_ready
echo [!] PostgreSQL container started, still initializing ^(port 5432^).
call :log "WARN" "PostgreSQL pg_isready did not report ready within 30s"
exit /b 0

:db_ready
echo [+] PostgreSQL is ready on port 5432.
call :log "INFO" "PostgreSQL is ready on port 5432"
exit /b 0

:db_docker_timeout
echo [!] Timed out waiting for Docker Desktop - continuing anyway.
call :log "WARN" "Timed out waiting for Docker Desktop (90s); skipped PostgreSQL"
exit /b 1

:db_no_docker
echo [!] Docker daemon not running - continuing to start other services anyway.
call :log "WARN" "Docker daemon not running; skipped PostgreSQL"
exit /b 1

:open_tab
rem %1=Tab Title, %2=Service key (_exec arg)
set "TAB_TITLE=%~1"
set "TAB_SVC=%~2"
where wt >nul 2>&1
if errorlevel 1 goto :open_tab_fallback
wt -w 0 nt --title "%TAB_TITLE%" -d "%ROOT_DIR%" cmd /k "run-sids.bat _exec %TAB_SVC%"
exit /b 0
:open_tab_fallback
start "%TAB_TITLE%" cmd /k "run-sids.bat _exec %TAB_SVC%"
exit /b 0

:launch_ai_tab
netstat -ano -p tcp | findstr /R /C:":8000 .*LISTENING" >nul 2>&1
if not errorlevel 1 goto :ai_already_up
echo [*] Opening AI Service tab ^(http://localhost:8000^)...
call :log "INFO" "Opening AI Service tab (logs\ai-service.log)"
call :open_tab "SIDS - AI Service (8000)" "ai-service"
exit /b 0
:ai_already_up
echo [!] AI Service port 8000 already listening.
call :log "INFO" "AI Service port 8000 already listening"
exit /b 0

:launch_api_tab
netstat -ano -p tcp | findstr /R /C:":8080 .*LISTENING" >nul 2>&1
if not errorlevel 1 goto :api_already_up
echo [*] Opening Core API tab ^(http://localhost:8080^)...
call :log "INFO" "Opening Core API tab (logs\core-api.log)"
call :open_tab "SIDS - Core API (8080)" "core-api"
exit /b 0
:api_already_up
echo [!] Core API port 8080 already listening.
call :log "INFO" "Core API port 8080 already listening"
exit /b 0

:launch_web_tab
set "WEB_WAIT_MODE=%~1"
if exist "%ROOT_DIR%\apps\web\node_modules" goto :web_check_port
echo [*] Installing web dependencies...
call :log "WARN" "apps\web\node_modules missing - running npm ci --prefix apps/web"
call :run_logged_task "web.log" "Install Web Dependencies" "npm ci --prefix apps/web"

:web_check_port
netstat -ano -p tcp | findstr /R /C:":5174 .*LISTENING" >nul 2>&1
if not errorlevel 1 goto :web_already_up
echo [*] Opening Web Frontend tab ^(http://localhost:5174^)...
call :log "INFO" "Opening Web Frontend tab on port 5174 (logs\web.log)"
call :open_tab "SIDS - Web Frontend (5174)" "web"
echo [*] Waiting for http://localhost:5174...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ready=$false; for($i=0;$i -lt 40;$i++){ try{ $r=Invoke-WebRequest -Uri 'http://localhost:5174' -UseBasicParsing -TimeoutSec 1; if($r.StatusCode -eq 200){$ready=$true;break} }catch{}; Start-Sleep -Milliseconds 500 }; if($ready){exit 0}else{exit 1}"
if not errorlevel 1 goto :web_check_api
echo [!] Port 5174 wait timed out after 20s.
call :log "WARN" "Port 5174 wait timed out after 20s"
:web_check_api
if /i not "%WEB_WAIT_MODE%"=="wait-api" goto :open_browser_ready
echo [*] Waiting for Core API ^(http://127.0.0.1:8080/actuator/health^) so browser loads without 502...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ready=$false; for($i=0;$i -lt 60;$i++){ try{ $r=Invoke-WebRequest -Uri 'http://127.0.0.1:8080/actuator/health' -UseBasicParsing -TimeoutSec 1; if($r.StatusCode -eq 200){$ready=$true;break} }catch{}; Start-Sleep -Milliseconds 500 }; if($ready){exit 0}else{exit 1}"
if not errorlevel 1 goto :open_browser_ready
echo [!] Core API took longer than 30s; opening browser anyway...
call :log "WARN" "Core API wait timed out after 30s; opening browser anyway"

:open_browser_ready
echo [+] Opening http://localhost:5174 in browser...
call :log "INFO" "Opened frontend in browser at http://localhost:5174"
start "" "http://localhost:5174"
exit /b 0

:web_already_up
echo [!] Web Frontend port 5174 already listening.
call :log "INFO" "Web Frontend port 5174 already listening"
if /i "%WEB_WAIT_MODE%"=="wait-api" goto :web_check_api
start "" "http://localhost:5174"
exit /b 0

:run_logged_task
set "SIDS_LOG_FILE=%LOG_DIR%\%~1"
set "SIDS_TASK_LABEL=%~2"
set "SIDS_RUN_CMD=%~3"
call :log "INFO" "Running [%SIDS_TASK_LABEL%]: %SIDS_RUN_CMD%"
echo.
echo [*] Running %SIDS_TASK_LABEL%...
echo     Log file: %SIDS_LOG_FILE%
echo ----------------------------------------------------------------------------
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ts=(Get-Date).ToString('yyyy-MM-dd HH:mm:ss'); $sw=[IO.StreamWriter]::new($env:SIDS_LOG_FILE,$true,[Text.UTF8Encoding]::new($false)); $sw.AutoFlush=$true; try{ $sw.WriteLine(''); $sw.WriteLine('['+$ts+'] === START: '+$env:SIDS_TASK_LABEL+' ==='); $sw.WriteLine('['+$ts+'] CMD: '+$env:SIDS_RUN_CMD); & cmd.exe /d /c ($env:SIDS_RUN_CMD+' 2>&1') | ForEach-Object { $line=[string]$_; [Console]::WriteLine($line); $sw.WriteLine($line) }; $ec=$LASTEXITCODE; $ts2=(Get-Date).ToString('yyyy-MM-dd HH:mm:ss'); $sw.WriteLine('['+$ts2+'] === END: '+$env:SIDS_TASK_LABEL+' (ExitCode='+$ec+') ===') } finally { $sw.Dispose() }; exit $ec"
set "TASK_EC=%ERRORLEVEL%"
if "%TASK_EC%"=="0" goto :task_ok
call :log "ERROR" "Failed [%SIDS_TASK_LABEL%] with ExitCode=%TASK_EC%"
echo [X] %SIDS_TASK_LABEL% failed with exit code %TASK_EC%.
exit /b %TASK_EC%
:task_ok
call :log "INFO" "Completed [%SIDS_TASK_LABEL%] with ExitCode=0"
echo [+] %SIDS_TASK_LABEL% succeeded.
exit /b 0

:show_log_tail
set "VIEW_LOG=%LOG_DIR%\%~1"
call :log "INFO" "Viewed log file: %~1"
cls
echo ============================================================================
echo   Log Tail (last 60 lines): %VIEW_LOG%
echo ============================================================================
echo.
if not exist "%VIEW_LOG%" goto :show_log_missing
powershell -NoProfile -ExecutionPolicy Bypass -Command "Get-Content -LiteralPath $env:VIEW_LOG -Tail 60 -Encoding UTF8"
goto :show_log_done
:show_log_missing
echo [!] Log file does not exist yet. Run the corresponding service first.
:show_log_done
echo.
echo ============================================================================
pause
goto :eof

:log
set "LOG_LVL=%~1"
set "LOG_MSG=%~2"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ts=(Get-Date).ToString('yyyy-MM-dd HH:mm:ss'); $line='['+$ts+'] ['+$env:LOG_LVL+'] '+$env:LOG_MSG; Add-Content -LiteralPath $env:LAUNCHER_LOG -Value $line -Encoding UTF8"
exit /b 0

rem ============================================================================
rem  Internal Service Tab Runner (_exec <service>)
rem ============================================================================
:exec_dispatch
set "SVC=%~2"
set "PYTHONUNBUFFERED=1"
if /i "%SVC%"=="ai-service" goto :exec_ai
if /i "%SVC%"=="core-api" goto :exec_api
if /i "%SVC%"=="web" goto :exec_web
echo [X] Unknown service target: %SVC%
call :log "ERROR" "Unknown _exec service target: %SVC%"
exit /b 1

:exec_ai
title SIDS - AI Service (Port 8000)
echo ============================================================================
echo   SIDS AI Service - http://localhost:8000
echo   Log file: %LOG_DIR%\ai-service.log
echo   Press Ctrl+C to stop this service.
echo ============================================================================
python -c "import uvicorn, fastapi" >nul 2>&1
if not errorlevel 1 goto :exec_ai_py
call :run_logged_task "ai-service.log" "AI Service (poetry uvicorn)" "poetry --directory services/ai-service run uvicorn sids_ai.app:app --app-dir src --reload --port 8000"
goto :exec_done
:exec_ai_py
call :run_logged_task "ai-service.log" "AI Service (python uvicorn)" "python -m uvicorn sids_ai.app:app --app-dir services/ai-service/src --reload --port 8000"
goto :exec_done

:exec_api
title SIDS - Core API (Port 8080)
echo ============================================================================
echo   SIDS Core API - http://localhost:8080
echo   Log file: %LOG_DIR%\core-api.log
echo   Press Ctrl+C to stop this service.
echo ============================================================================
call :run_logged_task "core-api.log" "Core API (Spring Boot)" "powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-core-api.ps1"
goto :exec_done

:exec_web
title SIDS - Web Frontend (Port 5174)
echo ============================================================================
echo   SIDS Web Frontend - http://localhost:5174
echo   Log file: %LOG_DIR%\web.log
echo   Press Ctrl+C to stop this service.
echo ============================================================================
call :run_logged_task "web.log" "Web Frontend (Vite 5174)" "npm --prefix apps/web run dev -- --port 5174 --strictPort --host"
goto :exec_done

:exec_done
echo.
echo [!] Service stopped. Review output above or in %LOG_DIR%.
exit /b %ERRORLEVEL%
