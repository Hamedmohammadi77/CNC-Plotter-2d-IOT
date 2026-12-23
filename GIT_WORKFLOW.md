# Git & Sync Guide (`CNC-Plotter-2d-IOT`)

Quick reference for **Amir-Hossein** (`android/`) and **Hamed** (`esp32/`) to work in parallel with zero merge conflicts.

---

## 1. The 3 Golden Rules

| Directory | Owner | Rule |
| :--- | :--- | :--- |
| `android/` | Amir-Hossein (`@amir-hossein-khodaei`) | Branch as `android/<short-topic>` |
| `esp32/` | Hamed (`@Hamedmohammadi77`) | Branch as `esp32/<short-topic>` |
| `api/` | **Shared (PROTOCOL v2)** | Update `api/`, `esp32/`, `android/`, and `simulator/` in lockstep after both sides agree |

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
