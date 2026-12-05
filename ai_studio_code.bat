$batPath = Join-Path ([Environment]::GetFolderPath("Desktop")) "SETUP_HAMED_ESP32.bat"

$batContent = @'
@echo off
setlocal EnableExtensions EnableDelayedExpansion
title CNC-Plotter-2d-IOT -- Hamed Phase 0 Setup (ESP32)

set "REPO_SLUG=Hamedmohammadi77/CNC-Plotter-2d-IOT"
set "REPO_URL=https://github.com/%REPO_SLUG%.git"
set "BASE_DIR=%~dp0"
set "REPO_DIR=%BASE_DIR%CNC-Plotter-2d-IOT"
set "START_BRANCH=esp32/hardware-bringup"
set "HAS_GH=0"

echo ====================================================================
echo   CNC-Plotter-2d-IOT -- Phase 0 Final Setup (Hamed / ESP32-S3)
echo ====================================================================
echo Target folder: "%REPO_DIR%"
echo.

call :refresh_path

:: --------------------------------------------------------------------
:: 1. Ensure Git is installed
:: --------------------------------------------------------------------
echo [1/6] Checking Git...
where git >nul 2>&1
if errorlevel 1 (
    echo Git not found. Attempting automatic install via winget...
    where winget >nul 2>&1
    if errorlevel 1 (
        echo winget is not available on this PC.
        echo Opening Git for Windows download page...
        start "" "https://git-scm.com/download/win"
        echo Install Git with default options, then double-click this file again.
        goto :fail
    )
    winget install --id Git.Git -e --source winget --accept-package-agreements --accept-source-agreements
    call :refresh_path
    where git >nul 2>&1
    if errorlevel 1 (
        echo Git was installed, but PATH did not refresh yet.
        echo Please close this window and double-click this file one more time.
        goto :fail
    )
)
for /f "delims=" %%v in ('git --version') do echo   OK: %%v

:: --------------------------------------------------------------------
:: 2. Ensure GitHub CLI (gh) is installed and signed in (with fallback)
:: --------------------------------------------------------------------
echo.
echo [2/6] Checking GitHub CLI (for browser login and repo admin settings)...
where gh >nul 2>&1
if errorlevel 1 (
    where winget >nul 2>&1
    if not errorlevel 1 (
        echo GitHub CLI not found. Installing automatically via winget...
        winget install --id GitHub.cli -e --source winget --accept-package-agreements --accept-source-agreements
        call :refresh_path
    )
)

where gh >nul 2>&1
if not errorlevel 1 (
    set "HAS_GH=1"
    for /f "delims=" %%v in ('gh --version ^| findstr /b "gh version"') do echo   OK: %%v
    gh auth status >nul 2>&1
    if errorlevel 1 (
        echo.
        echo Please sign in to GitHub as Hamedmohammadi77 in your browser:
        echo (Copy the one-time code shown below and press Enter.)
        echo.
        gh auth login --hostname github.com --git-protocol https --web --scopes repo,workflow
        if errorlevel 1 (
            echo   WARNING: GitHub CLI login was cancelled or failed. Falling back to Git login.
            set "HAS_GH=0"
        )
    )
    if "!HAS_GH!"=="1" (
        gh auth setup-git >nul 2>&1
        echo   OK: Signed in to GitHub CLI and wired Git HTTPS auth.
    )
) else (
    echo   INFO: GitHub CLI unavailable -- continuing with standard Git browser sign-in.
)

:: --------------------------------------------------------------------
:: 3. Clone or update repository
:: --------------------------------------------------------------------
echo.
echo [3/6] Fetching latest project files...
if exist "%REPO_DIR%\.git" (
    echo   Existing repository detected -- updating main...
    cd /d "%REPO_DIR%"
    git fetch origin --tags --prune
    if errorlevel 1 goto :fail
    git checkout main
    if errorlevel 1 goto :fail
    git pull --ff-only origin main
    if errorlevel 1 goto :fail
) else (
    if exist "%REPO_DIR%" (
        echo   ERROR: Folder "%REPO_DIR%" already exists and is not a Git repository.
        echo   Please run this file inside an empty directory.
        goto :fail
    )
    git clone "%REPO_URL%" "%REPO_DIR%"
    if errorlevel 1 (
        echo   ERROR: Clone failed. Make sure you signed in as Hamedmohammadi77.
        goto :fail
    )
    cd /d "%REPO_DIR%"
    git fetch origin --tags --prune
)
echo   OK: Repository is up to date on main.

:: --------------------------------------------------------------------
:: 4. Configure repo-local Git identity and parallel-dev guardrails
:: --------------------------------------------------------------------
echo.
echo [4/6] Applying repo-local Git settings and safety hooks...

set "GIT_NAME="
set "GIT_EMAIL="
for /f "delims=" %%i in ('git config --global user.name 2^>nul') do set "GIT_NAME=%%i"
for /f "delims=" %%i in ('git config --global user.email 2^>nul') do set "GIT_EMAIL=%%i"

if "!HAS_GH!"=="1" (
    set "GH_LOGIN="
    set "GH_ID="
    for /f "usebackq delims=" %%i in (`gh api user --jq ".login" 2^>nul`) do set "GH_LOGIN=%%i"
    for /f "usebackq delims=" %%i in (`gh api user --jq ".id" 2^>nul`) do set "GH_ID=%%i"

    if not defined GIT_NAME (
        for /f "usebackq delims=" %%i in (`gh api user --jq ".name" 2^>nul`) do set "GIT_NAME=%%i"
        if /i "!GIT_NAME!"=="null" set "GIT_NAME="
        if not defined GIT_NAME set "GIT_NAME=!GH_LOGIN!"
    )
    if not defined GIT_EMAIL (
        for /f "usebackq delims=" %%i in (`gh api user --jq ".email" 2^>nul`) do set "GIT_EMAIL=%%i"
        if /i "!GIT_EMAIL!"=="null" set "GIT_EMAIL="
        if not defined GIT_EMAIL if defined GH_ID if defined GH_LOGIN set "GIT_EMAIL=!GH_ID!+!GH_LOGIN!@users.noreply.github.com"
    )
)

if not defined GIT_NAME set "GIT_NAME=Hamed Mohammadi"
if not defined GIT_EMAIL set "GIT_EMAIL=Hamedmohammadi77@users.noreply.github.com"

git config --local user.name "!GIT_NAME!"
git config --local user.email "!GIT_EMAIL!"
git config --local core.hooksPath .githooks
git config --local core.autocrlf input
git config --local core.eol lf
git config --local pull.rebase true
git config --local rebase.autoStash true
git config --local fetch.prune true
git config --local push.autoSetupRemote true
git config --local push.default simple
git config --local merge.conflictstyle zdiff3
git config --local rerere.enabled true

echo   OK: Identity locked as "!GIT_NAME! <!GIT_EMAIL!>"
echo   OK: Pre-push safety hook (.githooks) and LF/rebase defaults enabled.

:: --------------------------------------------------------------------
:: 5. Apply GitHub repository admin settings
:: --------------------------------------------------------------------
echo.
echo [5/6] Applying GitHub repository merge settings...
set "GH_SETTINGS_OK=0"
if "!HAS_GH!"=="1" (
    gh repo set-default "%REPO_SLUG%" >nul 2>&1
    gh api -X PATCH "repos/%REPO_SLUG%" ^
        -F delete_branch_on_merge=true ^
        -F allow_update_branch=true ^
        -F allow_merge_commit=false ^
        -F allow_squash_merge=true ^
        -F allow_rebase_merge=true ^
        -f squash_merge_commit_title=PR_TITLE ^
        -f squash_merge_commit_message=PR_BODY >nul 2>&1
    if not errorlevel 1 (
        set "GH_SETTINGS_OK=1"
        echo   OK: GitHub repo settings updated (auto-delete branches, squash/rebase only, update-branch enabled).
    ) else (
        echo   WARNING: Could not update GitHub admin settings via API (check account is Hamedmohammadi77).
    )
)

if "!GH_SETTINGS_OK!"=="0" (
    echo   Manual 10-second fallback -- opening GitHub Settings in browser:
    echo     1. Under Pull Requests: UNCHECK "Allow merge commits"
    echo     2. CHECK "Always suggest updating pull request branches"
    echo     3. CHECK "Automatically delete head branches"
    start "" "https://github.com/%REPO_SLUG%/settings"
)

:: --------------------------------------------------------------------
:: 6. Prepare Hamed's starting ESP32 branch
:: --------------------------------------------------------------------
echo.
echo [6/6] Preparing ESP32 working branch (%START_BRANCH%)...
git show-ref --verify --quiet "refs/heads/%START_BRANCH%"
if errorlevel 1 (
    git checkout -b "%START_BRANCH%" main
) else (
    git checkout "%START_BRANCH%"
)
if errorlevel 1 goto :fail

echo.
echo ====================================================================
echo   PHASE 0 COMPLETE -- READY FOR PARALLEL DEVELOPMENT
echo ====================================================================
echo   Repo folder : "%REPO_DIR%"
echo   Active branch: %START_BRANCH%
echo   Your root   : esp32\   (Android is Amir-Hossein's; api\ is FROZEN v1.1)
echo.
echo   Daily workflow:
echo     1. Edit files inside esp32\
echo     2. git add -A ^&^& git commit -m "feat(esp32): your change"
echo     3. git push
echo     4. Open PR on GitHub (or run: gh pr create --fill)
echo ====================================================================
echo.
git status -sb
echo.
pause
exit /b 0

:refresh_path
if exist "C:\Program Files\Git\cmd\git.exe" set "PATH=C:\Program Files\Git\cmd;%PATH%"
if exist "%LOCALAPPDATA%\Programs\Git\cmd\git.exe" set "PATH=%LOCALAPPDATA%\Programs\Git\cmd;%PATH%"
if exist "C:\Program Files\GitHub CLI\gh.exe" set "PATH=C:\Program Files\GitHub CLI;%PATH%"
if exist "%LOCALAPPDATA%\Programs\GitHub CLI\gh.exe" set "PATH=%LOCALAPPDATA%\Programs\GitHub CLI;%PATH%"
exit /b 0

:fail
echo.
echo ====================================================================
echo   SETUP STOPPED -- Please review the message above and re-run.
echo ====================================================================
echo.
pause
exit /b 1
'@

# Windows .bat files require CRLF line endings and UTF-8 without BOM
$crlf = $batContent.Replace("`r`n", "`n").Replace("`n", "`r`n")
[System.IO.File]::WriteAllText($batPath, $crlf, [System.Text.UTF8Encoding]::new($false))
Write-Host "[OK] Created $batPath -- send this file to Hamed!"