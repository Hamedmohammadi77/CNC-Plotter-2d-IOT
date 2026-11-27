$ErrorActionPreference = "Stop"
$utf8NoBom = [System.Text.UTF8Encoding]::new($false)

# 1. Start a clean docs branch from main (keeps android/mvp-core purely for Android)
git checkout main
git pull --ff-only origin main
git checkout -B docs/git-workflow main

# 2. Write GIT_WORKFLOW.md in the repository root
$gitWorkflow = @'
# Git & Sync Guide (`CNC-Plotter-2d-IOT`)

Quick reference for **Amir-Hossein** (`android/`) and **Hamed** (`esp32/`) to work in parallel with zero merge conflicts.

---

## 1. The 3 Golden Rules

| Directory | Owner | Rule |
| :--- | :--- | :--- |
| `android/` | Amir-Hossein (`@amir-hossein-khodaei`) | Branch as `android/<short-topic>` |
| `esp32/` | Hamed (`@Hamedmohammadi77`) | Branch as `esp32/<short-topic>` |
| `api/` | **Shared (FROZEN v1.1)** | Never edit without both sides agreeing first |

1. **Never push directly to `main`** -- always work on a feature branch and merge via Pull Request.
2. **Stay inside your folder** (`android/` or `esp32/`) so you never collide on files.
3. **Keep `.githooks` active** (enabled automatically by setup) -- it stops accidental pushes to `main` or `api/`.

---

## 2. Daily Workflow (5 Steps)

### Step 1 -- Start a new task from fresh `main`
```powershell
git checkout main
git pull --ff-only origin main
git checkout -b android/binary-codec     # or: esp32/stepper-tuning
```

### Step 2 -- Save your work in small, clear commits
```powershell
git status -sb
git add -A
git commit -m "feat(android): add v1.1 binary codec and CRC-8 tests"
```
*(Commit prefixes: `feat(...)`, `fix(...)`, `refactor(...)`, `docs(...)`, `chore(...)`, `test(...)`.)*

### Step 3 -- Sync with `main` before opening/updating a PR
```powershell
git fetch origin
git rebase origin/main
```

### Step 4 -- Push your branch & open a Pull Request
```powershell
git push
gh pr create --fill
gh pr checks --watch
```

### Step 5 -- Merge & clean up (once CI is green)
```powershell
gh pr merge --squash --delete-branch
git checkout main
git pull --ff-only origin main
```

---

## 3. How to Sync Up When Your Teammate Merges Something

### Case A: You finished your last task and are on `main`
```powershell
git checkout main
git pull --ff-only origin main
```

### Case B: You are in the middle of your own branch (`android/...` or `esp32/...`)
```powershell
git fetch origin
git rebase origin/main
```
- Because `rebase.autoStash=true` is enabled, Git automatically stashes and restores any uncommitted edits.
- If you already pushed this branch earlier, update your PR safely with:
```powershell
git push --force-with-lease
```
*(Never use plain `--force`; `--force-with-lease` refuses to overwrite someone else's commits.)*

---

## 4. What CI Runs Automatically

CI is path-filtered to stay fast and save GitHub Actions minutes:

| What You Changed | Workflows Triggered |
| :--- | :--- |
| `android/**` | `CI - Android App` + `PR Scope Guard` (skips ESP32) |
| `esp32/firmware/**` | `CI - ESP32 Firmware` (`core` + `full`) + `PR Scope Guard` |
| `api/**` | **All CI workflows** (`API` + `ESP32` + `Android` + `PR Scope Guard`) |
| `docs/**` or `*.md` | `PR Scope Guard` only (~8s) |

---

## 5. Quick "Oops" Recovery Cheatsheet

### "I accidentally committed on `main` and `.githooks/pre-push` blocked me!"
Move your commits cleanly onto a new branch and reset `main` back to `origin/main` (zero work lost):
```powershell
git checkout -b android/my-work main      # or esp32/my-work
git branch -f main origin/main
git push
```

### "A rebase stopped on a conflict!"
1. Open the conflicted file(s) and resolve `<<<<<<<` / `=======` / `>>>>>>>`.
2. Continue:
```powershell
git add -A
git rebase --continue
```
*(Or cancel the rebase safely anytime with `git rebase --abort`.)*

### "I want to edit my last local commit without losing my code"
```powershell
git reset --soft HEAD~1
```

### "We BOTH agreed to update frozen `api/`"
In PowerShell (intentional hook override for one command):
```powershell
$env:ALLOW_API_EDIT = "1"; git push; Remove-Item Env:ALLOW_API_EDIT
```

---

## 6. Handy `gh` CLI Commands

```powershell
gh pr list                         # See open PRs from both of you
gh pr status                       # Status of your current branch PR
gh pr checks --watch               # Live-watch CI checks in terminal
gh run list -L 5                   # Recent CI runs
gh run view <run-id> --log-failed  # Print only failing CI logs
```
'@

[System.IO.File]::WriteAllText((Join-Path (Get-Location) "GIT_WORKFLOW.md"), $gitWorkflow.Replace("`r`n", "`n").TrimEnd("`n") + "`n", $utf8NoBom)
Write-Host "[OK] Created GIT_WORKFLOW.md"

# 3. Link GIT_WORKFLOW.md in README.md Documentation Index
$readmePath = Join-Path (Get-Location) "README.md"
$readmeTxt = [System.IO.File]::ReadAllText($readmePath, $utf8NoBom).Replace("`r`n", "`n")
$oldRow = '| **Shared** | [`docs/00_SYSTEM_INVARIANTS.md`](docs/00_SYSTEM_INVARIANTS.md) &bull; [`docs/PARALLEL_DEV_GUIDE.md`](docs/PARALLEL_DEV_GUIDE.md) |'
$newRow = '| **Shared** | [`GIT_WORKFLOW.md`](GIT_WORKFLOW.md) &bull; [`docs/00_SYSTEM_INVARIANTS.md`](docs/00_SYSTEM_INVARIANTS.md) &bull; [`docs/PARALLEL_DEV_GUIDE.md`](docs/PARALLEL_DEV_GUIDE.md) |'
if ($readmeTxt.Contains($oldRow)) {
    [System.IO.File]::WriteAllText($readmePath, $readmeTxt.Replace($oldRow, $newRow), $utf8NoBom)
    Write-Host "[OK] Linked GIT_WORKFLOW.md in README.md"
}

# 4. Commit, push PR, verify, merge, and sync android/mvp-core to latest main
git add GIT_WORKFLOW.md README.md
git commit -m "docs: add root GIT_WORKFLOW.md quick guide for parallel sync"
git push
gh pr create --base main --head docs/git-workflow `
  --title "docs: add root GIT_WORKFLOW.md sync & recovery guide" `
  --body "Adds a concise root Git & sync cheatsheet for Amir-Hossein (android/) and Hamed (esp32/), linked from README.md."
gh pr checks --watch
gh pr merge --squash --delete-branch

# 5. Update main and rebase your fresh android/mvp-core branch onto it
git checkout main
git pull --ff-only origin main
git checkout -B android/mvp-core main
git status -sb
