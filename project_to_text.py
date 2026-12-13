import os
import sys
import re
import json
import argparse
import subprocess
from datetime import datetime

PROJECT_NAME = "CNC-Plotter-2d-IOT"
DEFAULT_OUTPUT_FILE = "project_full_context.txt"
DEFAULT_MAX_FILE_SIZE_KB = 64

IGNORE_DIRS = {
    '.git', '.idea', '.vscode', '.gradle', '.kotlin', '.cxx', '.pio', '.espressif',
    'build', 'out', 'dist', 'target', 'bin', 'obj', 'coverage', 'captures',
    'managed_components', 'cmake-build-debug', 'cmake-build-release',
    'node_modules', '__pycache__', '.pytest_cache', '.mypy_cache', '.tox',
    'venv', '.venv', 'env', 'vendor', 'Pods', 'github-settings-backup'
}

IGNORE_FILES_LOWER = {
    'package-lock.json', 'yarn.lock', 'pnpm-lock.yaml', 'bun.lockb',
    'cargo.lock', 'poetry.lock', 'pipfile.lock', 'composer.lock',
    'gradle-wrapper.jar', 'gradlew', 'gradlew.bat', 'local.properties',
    'sdkconfig', 'sdkconfig.old', '.ds_store', 'thumbs.db',
    DEFAULT_OUTPUT_FILE.lower(), os.path.basename(__file__).lower()
}

INCLUDE_EXTENSIONS = {
    '.kt', '.kts', '.java', '.xml', '.gradle', '.pro', '.aidl',
    '.c', '.cpp', '.cc', '.cxx', '.h', '.hpp', '.hh', '.hxx', '.ino', '.s', '.ld', '.cmake',
    '.proto',
    '.py', '.sh', '.bash', '.zsh', '.ps1', '.bat',
    '.html', '.css', '.js', '.ts',
    '.json', '.yml', '.yaml', '.toml', '.properties', '.ini', '.cfg', '.conf', '.csv',
    '.md', '.mdx', '.txt'
}

CRITICAL_FILENAMES = {
    'platformio.ini', 'CMakeLists.txt', 'Makefile', 'sdkconfig.defaults', 'partitions.csv',
    'Kconfig', 'Kconfig.projbuild', 'AndroidManifest.xml',
    'build.gradle', 'build.gradle.kts', 'settings.gradle', 'settings.gradle.kts',
    'gradle.properties', 'libs.versions.toml', 'proguard-rules.pro',
    'README.md', '.gitignore', '.gitattributes', '.editorconfig',
    '.env.example', '.env.sample', '.env.template'
}

SENSITIVE_FILENAMES_LOWER = {
    '.env', '.env.local', '.env.development', '.env.production', '.env.test', '.env.staging',
    'secrets.properties', 'keystore.properties', 'wifi_credentials.h'
}

SECRET_REGEXES = [
    (re.compile(r'(sk-[a-zA-Z0-9]{20,})'), '[REDACTED_OPENAI_KEY]'),
    (re.compile(r'(sk-ant-[a-zA-Z0-9\-_]{20,})'), '[REDACTED_ANTHROPIC_KEY]'),
    (re.compile(r'(AIza[0-9A-Za-z\-_]{35})'), '[REDACTED_GOOGLE_API_KEY]'),
    (re.compile(r'(gh[pousr]_[A-Za-z0-9_]{30,})'), '[REDACTED_GITHUB_TOKEN]'),
    (re.compile(r'(AKIA[0-9A-Z]{16})'), '[REDACTED_AWS_ACCESS_KEY]'),
    (re.compile(r'-----BEGIN [A-Z ]+ PRIVATE KEY-----[\s\S]*?-----END [A-Z ]+ PRIVATE KEY-----'), '[REDACTED_PRIVATE_KEY]'),
    (re.compile(r'(?i)(\b(?:hmac_secret|storePassword|keyPassword|keystore_password|wifi_pass(?:word)?)\b\s*[=:]\s*)(["\'])([^"\'\r\n]+)(\2)'), r'\1\2[REDACTED]\4'),
]


def run_cmd(cmd, cwd=None, timeout=10):
    try:
        res = subprocess.run(
            cmd, cwd=cwd, capture_output=True, text=True,
            encoding='utf-8', errors='replace', timeout=timeout
        )
        if res.returncode == 0:
            return res.stdout.strip()
    except Exception:
        pass
    return None


def find_repo_root(start_dir):
    top = run_cmd(['git', 'rev-parse', '--show-toplevel'], cwd=start_dir)
    if top and os.path.isdir(top):
        return os.path.abspath(top)
    return os.path.abspath(start_dir)


def get_git_ignored_paths(repo_root):
    out = run_cmd(['git', 'ls-files', '--others', '-i', '--exclude-standard', '--directory'], cwd=repo_root)
    if not out:
        return set()
    ignored = set()
    for line in out.splitlines():
        clean = line.strip().replace("\\", "/").strip('/')
        if clean:
            ignored.add(clean)
    return ignored


def is_git_ignored(rel_path_posix, git_ignored):
    if not git_ignored:
        return False
    parts = rel_path_posix.split('/')
    for i in range(1, len(parts) + 1):
        if '/'.join(parts[:i]) in git_ignored:
            return True
    return False


def is_excluded_path(rel_path_posix, name, extra_excludes):
    if not extra_excludes:
        return False
    if name in extra_excludes or rel_path_posix in extra_excludes:
        return True
    for ex in extra_excludes:
        if rel_path_posix.startswith(ex + '/'):
            return True
    return False


def redact_sensitive_content(filename, content):
    notice = "# [SECURITY NOTICE: Values in this file have been automatically redacted for AI safety]"
    if filename.lower().endswith(('.h', '.hpp')):
        notice = "// [SECURITY NOTICE: Values in this file have been automatically redacted for AI safety]"
        redacted_lines = [notice]
        define_re = re.compile(r'^(\s*#define\s+\w+\s+)(.+)$')
        assign_re = re.compile(r'^([^=]+=\s*)(["\'])([^"\']*)(\2)(.*)$')
        for line in content.splitlines():
            m_def = define_re.match(line)
            m_asg = assign_re.match(line)
            if m_def:
                redacted_lines.append(f'{m_def.group(1)}"[REDACTED]"')
            elif m_asg:
                redacted_lines.append(f'{m_asg.group(1)}{m_asg.group(2)}[REDACTED]{m_asg.group(4)}{m_asg.group(5)}')
            else:
                redacted_lines.append(line)
        return "\n".join(redacted_lines)

    redacted_lines = [notice]
    for line in content.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith('#'):
            redacted_lines.append(line)
        elif '=' in line:
            key, val = line.split('=', 1)
            val_stripped = val.strip().strip('"').strip("'")
            if val_stripped == "" or val_stripped.lower() in ('true', 'false', 'development', 'production', 'local', 'test'):
                redacted_lines.append(line)
            else:
                redacted_lines.append(f"{key}=[REDACTED]")
        else:
            redacted_lines.append(line)
    return "\n".join(redacted_lines)


def sanitize_secrets(content):
    for pattern, replacement in SECRET_REGEXES:
        content = pattern.sub(replacement, content)
    return content


def select_target_paths(repo_root, git_ignored):
    try:
        entries = sorted(os.listdir(repo_root), key=str.lower)
        subdirs = [
            d for d in entries
            if os.path.isdir(os.path.join(repo_root, d))
            and d not in IGNORE_DIRS
            and not d.startswith('.')
            and not is_git_ignored(d, git_ignored)
        ]
    except Exception as e:
        print(f"Error reading root directories: {e}")
        subdirs = []

    options = {}
    index = 1
    for folder in subdirs:
        options[str(index)] = (folder, os.path.join(repo_root, folder))
        index += 1

    full_key = str(index)
    options[full_key] = ("Full Project (All roots except excluded)", repo_root)

    print(f"\n[{PROJECT_NAME}] Select target folder(s) (comma-separated allowed, e.g. 1,2):")
    for key, (label, _) in options.items():
        print(f"  [{key}] {label}")

    try:
        choice = input(f"\nEnter choice (1-{index}) [Default: {full_key}]: ").strip()
    except (EOFError, KeyboardInterrupt):
        print("\nCancelled by user.")
        sys.exit(0)

    if not choice:
        return [repo_root], True

    tokens = [c.strip() for c in choice.split(',') if c.strip()]
    if full_key in tokens:
        return [repo_root], True

    selected = []
    for tok in tokens:
        if tok in options:
            path = os.path.abspath(options[tok][1])
            if os.path.exists(path) and path not in selected:
                selected.append(path)

    if not selected:
        print("\nInvalid choice. Defaulting to full project scan.\n")
        return [repo_root], True

    return selected, False


def get_repo_and_git_context(repo_root):
    print("Fetching Git & GitHub metadata...")
    lines = []

    branch = run_cmd(['git', 'rev-parse', '--abbrev-ref', 'HEAD'], cwd=repo_root)
    if branch:
        lines.append(f"Active Git Branch: {branch}")

        status = run_cmd(['git', 'status', '--short'], cwd=repo_root)
        if status:
            status_lines = status.splitlines()
            lines.append("\nUncommitted Working Tree Changes (git status):")
            for s_line in status_lines[:25]:
                lines.append(f"  {s_line}")
            if len(status_lines) > 25:
                lines.append("  ... (additional modified/untracked files omitted)")
        else:
            lines.append("Working Tree Status: Clean")

        log = run_cmd(['git', 'log', '-n', '8', '--oneline', '--decorate'], cwd=repo_root)
        if log:
            lines.append("\nRecent Commits (git log):")
            for l_line in log.splitlines():
                lines.append(f"  {l_line}")

    gh_out = run_cmd(
        ['gh', 'repo', 'view', '--json', 'name,description,url,homepageUrl,visibility,defaultBranchRef,repositoryTopics,languages'],
        cwd=repo_root,
        timeout=10
    )
    if gh_out:
        try:
            data = json.loads(gh_out)
            lines.append("\nGitHub Repository Metadata:")
            lines.append(f"  Name:        {data.get('name', 'N/A')}")
            lines.append(f"  Visibility:  {data.get('visibility', 'N/A')}")
            lines.append(f"  Description: {data.get('description') or 'N/A'}")
            lines.append(f"  URL:         {data.get('url', 'N/A')}")
            default_ref = data.get('defaultBranchRef') or {}
            if default_ref.get('name'):
                lines.append(f"  Default Ref: {default_ref['name']}")
            if data.get('homepageUrl'):
                lines.append(f"  Homepage:    {data.get('homepageUrl')}")

            topics = data.get('repositoryTopics') or []
            topic_names = [t.get('name', '') for t in topics if isinstance(t, dict) and t.get('name')]
            if topic_names:
                lines.append(f"  Topics:      {', '.join(topic_names)}")

            langs = data.get('languages') or []
            lang_names = [l['node']['name'] for l in langs if isinstance(l, dict) and 'node' in l]
            if lang_names:
                lines.append(f"  Languages:   {', '.join(lang_names)}")
        except Exception:
            pass

    if not lines:
        return "No Git or GitHub metadata available."

    return "\n".join(lines)


def is_binary_file(filepath):
    try:
        with open(filepath, 'rb') as f:
            chunk = f.read(2048)
            if b'\0' in chunk:
                return True
    except Exception:
        return True
    return False


def should_include_file(filename):
    lower_name = filename.lower()
    if lower_name in SENSITIVE_FILENAMES_LOWER or (lower_name.startswith('.env.') and filename not in CRITICAL_FILENAMES):
        return True, True
    if filename in CRITICAL_FILENAMES:
        return True, False
    _, ext = os.path.splitext(filename)
    if ext.lower() in INCLUDE_EXTENSIONS:
        return True, False
    return False, False


def get_tree_structure(repo_root, target_paths, is_full_project, git_ignored, extra_excludes):
    tree_lines = []

    def build_tree(dir_path, prefix=""):
        try:
            entries = sorted(
                os.listdir(dir_path),
                key=lambda s: (not os.path.isdir(os.path.join(dir_path, s)), s.lower())
            )
        except PermissionError:
            return

        valid_entries = []
        for entry in entries:
            full_path = os.path.join(dir_path, entry)
            rel_posix = os.path.relpath(full_path, repo_root).replace("\\", "/")
            if is_git_ignored(rel_posix, git_ignored):
                continue
            if is_excluded_path(rel_posix, entry, extra_excludes):
                continue
            if os.path.isdir(full_path):
                if entry not in IGNORE_DIRS:
                    valid_entries.append((entry, full_path, True))
            else:
                if entry.lower() not in IGNORE_FILES_LOWER:
                    valid_entries.append((entry, full_path, False))

        for idx, (name, full_path, is_dir) in enumerate(valid_entries):
            is_last = (idx == len(valid_entries) - 1)
            connector = "└── " if is_last else "├── "
            if is_dir:
                tree_lines.append(f"{prefix}{connector}{name}/")
                next_prefix = prefix + ("    " if is_last else "│   ")
                build_tree(full_path, next_prefix)
            else:
                tree_lines.append(f"{prefix}{connector}{name}")

    root_name = os.path.basename(os.path.abspath(repo_root)) or repo_root
    tree_lines.append(f"{root_name}/")

    if is_full_project:
        build_tree(repo_root)
    else:
        filtered_targets = []
        for t in target_paths:
            rel_posix = os.path.relpath(t, repo_root).replace("\\", "/")
            name = os.path.basename(t)
            if not is_excluded_path(rel_posix, name, extra_excludes):
                filtered_targets.append((rel_posix, t, os.path.isdir(t)))

        for idx, (rel_posix, full_path, is_dir) in enumerate(filtered_targets):
            is_last = (idx == len(filtered_targets) - 1)
            connector = "└── " if is_last else "├── "
            if is_dir:
                tree_lines.append(f"{connector}{rel_posix}/")
                next_prefix = "    " if is_last else "│   "
                build_tree(full_path, next_prefix)
            else:
                tree_lines.append(f"{connector}{rel_posix}")

    return "\n".join(tree_lines)


def collect_files(repo_root, target_paths, git_ignored, extra_excludes):
    collected = []
    seen = set()

    def try_add_file(file_path):
        abs_path = os.path.abspath(file_path)
        if abs_path in seen:
            return
        filename = os.path.basename(abs_path)
        if filename.lower() in IGNORE_FILES_LOWER:
            return
        rel_posix = os.path.relpath(abs_path, repo_root).replace("\\", "/")
        if is_git_ignored(rel_posix, git_ignored):
            return
        if is_excluded_path(rel_posix, filename, extra_excludes):
            return
        seen.add(abs_path)
        collected.append((abs_path, rel_posix, filename))

    for target in target_paths:
        if os.path.isfile(target):
            try_add_file(target)
            continue

        rel_target = os.path.relpath(target, repo_root).replace("\\", "/")
        if rel_target != "." and is_excluded_path(rel_target, os.path.basename(target), extra_excludes):
            continue

        for root, dirs, files in os.walk(target):
            next_dirs = []
            for d in sorted(dirs, key=str.lower):
                if d in IGNORE_DIRS:
                    continue
                d_rel = os.path.relpath(os.path.join(root, d), repo_root).replace("\\", "/")
                if is_git_ignored(d_rel, git_ignored):
                    continue
                if is_excluded_path(d_rel, d, extra_excludes):
                    continue
                next_dirs.append(d)
            dirs[:] = next_dirs

            for f in sorted(files, key=str.lower):
                try_add_file(os.path.join(root, f))

    collected.sort(key=lambda item: item[1].lower())
    return collected


def read_and_process_file(file_path, filename, max_bytes, is_sensitive):
    file_size = os.path.getsize(file_path)
    was_truncated = False

    with open(file_path, 'rb') as f:
        if file_size <= max_bytes:
            content = f.read().decode('utf-8', errors='replace')
        else:
            was_truncated = True
            head_budget = int(max_bytes * 0.65)
            tail_budget = int(max_bytes * 0.25)

            head_content = f.read(head_budget).decode('utf-8', errors='replace')
            last_nl = head_content.rfind('\n')
            if last_nl != -1:
                head_content = head_content[:last_nl]

            try:
                f.seek(max(0, file_size - tail_budget))
                tail_content = f.read().decode('utf-8', errors='replace')
                first_nl = tail_content.find('\n')
                if first_nl != -1:
                    tail_content = tail_content[first_nl + 1:]
            except Exception:
                tail_content = ""

            kept_bytes = len(head_content.encode('utf-8')) + len(tail_content.encode('utf-8'))
            omitted_kb = max(0.0, (file_size - kept_bytes) / 1024.0)
            content = (
                f"{head_content}\n\n"
                f"// [... TRUNCATED ~{omitted_kb:.1f}KB OF CONTENT TO FIT CONTEXT BUDGET ...]\n\n"
                f"{tail_content}"
            )

    content = content.replace('\r\n', '\n').replace('\r', '\n')

    if is_sensitive:
        content = redact_sensitive_content(filename, content)
    else:
        content = sanitize_secrets(content)

    line_count = content.count('\n') + 1 if content else 0
    return content, line_count, was_truncated


def copy_to_clipboard(text):
    if sys.platform == 'win32':
        try:
            proc = subprocess.Popen(
                ['powershell', '-NoProfile', '-Command', '[Console]::InputEncoding = [System.Text.Encoding]::UTF8; [Console]::In.ReadToEnd() | Set-Clipboard'],
                stdin=subprocess.PIPE,
                close_fds=True
            )
            proc.communicate(input=text.encode('utf-8'))
            return proc.returncode == 0
        except Exception:
            return False

    commands = [['pbcopy']] if sys.platform == 'darwin' else [
        ['wl-copy'], ['xclip', '-selection', 'clipboard'], ['xsel', '--clipboard', '--input']
    ]

    for cmd in commands:
        try:
            proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, close_fds=True)
            proc.communicate(input=text.encode('utf-8'))
            if proc.returncode == 0:
                return True
        except Exception:
            continue
    return False


def parse_args():
    parser = argparse.ArgumentParser(
        description=f"Aggregate {PROJECT_NAME} codebase into an AI-agent-friendly context file."
    )
    parser.add_argument("-t", "--target", nargs="+", help="Target directory or file path(s) relative to repo root")
    parser.add_argument("-e", "--exclude", nargs="*", default=[], help="Extra directory/file paths to exclude (e.g. docs esp32/sketch_oct30a)")
    parser.add_argument("--no-docs", action="store_true", help="Exclude docs/ to reduce token budget")
    parser.add_argument("--no-v1", action="store_true", help="Exclude legacy v1 esp32/sketch_oct30a/ prototype")
    parser.add_argument("-o", "--output", default=DEFAULT_OUTPUT_FILE, help=f"Output file path (default: {DEFAULT_OUTPUT_FILE})")
    parser.add_argument("-m", "--max-size", type=int, default=DEFAULT_MAX_FILE_SIZE_KB, help=f"Max size per file in KB before smart truncation (default: {DEFAULT_MAX_FILE_SIZE_KB})")
    parser.add_argument("-f", "--format", choices=["xml", "text"], default="xml", help="Output format: 'xml' or 'text'")
    parser.add_argument("-l", "--line-numbers", action="store_true", help="Prepend line numbers to every line of code")
    parser.add_argument("-c", "--clipboard", action="store_true", help="Copy generated context to clipboard")
    return parser.parse_args()


def main():
    args = parse_args()
    max_file_size_bytes = args.max_size * 1024
    output_file = args.output

    IGNORE_FILES_LOWER.add(os.path.basename(output_file).lower())

    repo_root = find_repo_root(os.getcwd())
    git_ignored = get_git_ignored_paths(repo_root)

    extra_excludes = {p.replace("\\", "/").strip("/") for p in args.exclude if p.strip()}
    if args.no_docs:
        extra_excludes.add("docs")
    if args.no_v1:
        extra_excludes.add("esp32/sketch_oct30a")

    if args.target:
        target_paths = []
        is_full_project = False
        for t in args.target:
            resolved = os.path.abspath(os.path.join(repo_root, t)) if not os.path.isabs(t) else os.path.abspath(t)
            if not os.path.exists(resolved):
                print(f"Error: Target path '{t}' does not exist.")
                sys.exit(1)
            if resolved == repo_root:
                is_full_project = True
            if resolved not in target_paths:
                target_paths.append(resolved)
        if is_full_project:
            target_paths = [repo_root]
    else:
        target_paths, is_full_project = select_target_paths(repo_root, git_ignored)

    scope_label = "FULL PROJECT" if is_full_project else ", ".join(
        os.path.relpath(p, repo_root).replace("\\", "/") for p in target_paths
    )
    print(f"\nRepository Root: {repo_root}")
    print(f"Selected Scope : {scope_label}")
    if extra_excludes:
        print(f"Extra Excludes : {', '.join(sorted(extra_excludes))}")
    if git_ignored:
        print(f"Gitignore Rules: {len(git_ignored)} paths loaded")

    file_stats = []
    total_files_processed = 0
    total_files_truncated = 0
    total_binaries_skipped = 0

    with open(output_file, 'w', encoding='utf-8', newline='\n') as outfile:
        if args.format == "xml":
            outfile.write("<project_context>\n")
            outfile.write("<system_instructions>\n")
            outfile.write(f"You are analyzing a codebase snapshot of {PROJECT_NAME} (ESP32-S3 CNC Plotter + Shared Wire API + Android App).\n")
            outfile.write("Monorepo layout: android/ (mobile brain), api/ (shared wire contract), esp32/ (firmware muscle), docs/ (specifications).\n")
            outfile.write("1. Review <repository_metadata> and <directory_tree> first to understand current structure and git state.\n")
            outfile.write("2. Source files are enclosed in <file path=\"...\"> tags with relative paths from the repository root.\n")
            outfile.write("3. Any sensitive credentials or keys have been replaced with [REDACTED].\n")
            outfile.write("</system_instructions>\n\n")
        else:
            outfile.write(f"PROJECT CONTEXT FILE: {PROJECT_NAME}\n")
            outfile.write("Monorepo layout: android/ | api/ | esp32/ | docs/\n\n")

        repo_info = get_repo_and_git_context(repo_root)
        if args.format == "xml":
            outfile.write("<repository_metadata>\n")
            outfile.write(f"Generated: {datetime.now().isoformat(timespec='seconds')}\n")
            outfile.write(f"Scope: {scope_label}\n")
            if extra_excludes:
                outfile.write(f"Excluded: {', '.join(sorted(extra_excludes))}\n")
            outfile.write(repo_info + "\n")
            outfile.write("</repository_metadata>\n\n")
        else:
            outfile.write("REPOSITORY & GIT CONTEXT:\n" + "=" * 30 + "\n")
            outfile.write(f"Scope: {scope_label}\n")
            outfile.write(repo_info + "\n" + "=" * 30 + "\n\n")

        print("Generating directory tree...")
        tree = get_tree_structure(repo_root, target_paths, is_full_project, git_ignored, extra_excludes)
        if args.format == "xml":
            outfile.write("<directory_tree>\n")
            outfile.write(tree + "\n")
            outfile.write("</directory_tree>\n\n")
            outfile.write("<files>\n")
        else:
            outfile.write("PROJECT DIRECTORY STRUCTURE:\n" + "=" * 30 + "\n")
            outfile.write(tree + "\n" + "=" * 30 + "\n\n")
            outfile.write("FILE CONTENTS:\n" + "=" * 30 + "\n")

        print(f"Extracting file contents (Smart-truncating files > {args.max_size}KB)...")
        files_to_scan = collect_files(repo_root, target_paths, git_ignored, extra_excludes)

        for file_path, display_path, filename in files_to_scan:
            should_include, is_sensitive = should_include_file(filename)
            if not should_include:
                continue

            if is_binary_file(file_path):
                total_binaries_skipped += 1
                continue

            try:
                content, line_count, was_truncated = read_and_process_file(
                    file_path, filename, max_file_size_bytes, is_sensitive
                )

                if args.line_numbers and content:
                    content = "\n".join(
                        f"{idx + 1:4d} | {line}"
                        for idx, line in enumerate(content.splitlines())
                    )

                file_size_kb = os.path.getsize(file_path) / 1024.0
                trunc_attr = ' truncated="true"' if was_truncated else ''
                redacted_attr = ' redacted="true"' if is_sensitive else ''

                if args.format == "xml":
                    outfile.write(
                        f'\n<file path="{display_path}" lines="{line_count}" '
                        f'size_kb="{file_size_kb:.1f}"{trunc_attr}{redacted_attr}>\n'
                    )
                    outfile.write(content)
                    if content and not content.endswith('\n'):
                        outfile.write('\n')
                    outfile.write("</file>\n")
                else:
                    outfile.write(f"\n\n--- FILE: {display_path} (Lines: {line_count}, Size: {file_size_kb:.1f}KB) ---\n")
                    outfile.write(content)
                    outfile.write(f"\n--- END OF FILE: {display_path} ---\n")

                total_files_processed += 1
                if was_truncated:
                    total_files_truncated += 1
                file_stats.append((display_path, len(content), line_count, was_truncated))
                status_tag = " [TRUNCATED]" if was_truncated else (" [REDACTED]" if is_sensitive else "")
                print(f"  Processed: {display_path}{status_tag}")

            except Exception as e:
                print(f"  Error reading {display_path}: {e}")

        if args.format == "xml":
            outfile.write("\n</files>\n</project_context>\n")

    total_size_bytes = os.path.getsize(output_file)
    est_tokens = total_size_bytes // 4

    print("\n" + "=" * 50)
    print("CONTEXT GENERATION COMPLETE")
    print("=" * 50)
    print(f"Output File       : {os.path.abspath(output_file)}")
    print(f"Scope             : {scope_label}")
    print(f"Format            : {args.format.upper()}")
    print(f"Files Included    : {total_files_processed} ({total_files_truncated} truncated, {total_binaries_skipped} binaries skipped)")
    print(f"Total Output Size : {total_size_bytes / 1024:.1f} KB")
    print(f"Estimated Tokens  : ~{est_tokens:,} tokens")

    if file_stats:
        print("\nTop 5 Largest Files in Context (by token weight):")
        top_files = sorted(file_stats, key=lambda x: x[1], reverse=True)[:5]
        for path, chars, lines, trunc in top_files:
            t_flag = " (truncated)" if trunc else ""
            print(f"  - {path}: ~{chars // 4:,} tokens ({lines} lines){t_flag}")

    if args.clipboard:
        with open(output_file, 'r', encoding='utf-8') as f:
            full_text = f.read()
        if copy_to_clipboard(full_text):
            print("\n[Clipboard]: Context successfully copied to system clipboard!")
        else:
            print("\n[Clipboard]: Could not copy to system clipboard.")

    print("=" * 50)


if __name__ == "__main__":
    main()