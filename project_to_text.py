import os
import sys
import re
import json
import fnmatch
import argparse
import subprocess
from collections import defaultdict
from datetime import datetime

DEFAULT_MAX_FILE_SIZE_KB = 48
SMALL_DATA_FULL_KB = 8
LARGE_READ_GUARD_BYTES = 512 * 1024
DEFAULT_PREVIEW_LINES = 25
DEFAULT_HEAD_LINES = 60
DEFAULT_TAIL_LINES = 20
MAX_PREVIEW_BYTES = 3072
MAX_TRUNCATED_BYTES = 8192
MAX_LINE_CHARS_IN_PREVIEW = 400

IGNORE_DIRS = {
    '.git', '.hg', '.svn', '.idea', '.vscode', '.vs',
    '.gradle', '.kotlin', '.cxx', '.pio', '.espressif', '.dart_tool',
    '.next', '.nuxt', '.svelte-kit', '.astro', '.vercel', '.netlify',
    '.turbo', '.parcel-cache', '.cache', '.ipynb_checkpoints',
    'build', 'out', 'dist', 'target', 'bin', 'obj', 'coverage', 'htmlcov', 'captures',
    'managed_components', 'cmake-build-debug', 'cmake-build-release',
    'node_modules', 'bower_components', 'vendor', 'pods',
    '__pycache__', '.pytest_cache', '.mypy_cache', '.ruff_cache', '.tox', '.nox',
    'venv', '.venv', 'env', '.env_venv', 'wandb', 'mlruns',
}

IGNORE_FILES_LOWER = {
    'package-lock.json', 'yarn.lock', 'pnpm-lock.yaml', 'bun.lockb',
    'cargo.lock', 'poetry.lock', 'pipfile.lock', 'composer.lock',
    'gemfile.lock', 'pubspec.lock', 'flake.lock', 'dependencies.lock',
    'gradle-wrapper.jar', 'gradlew', 'gradlew.bat', 'local.properties',
    'compile_commands.json', 'sdkconfig', 'sdkconfig.old',
    '.ds_store', 'thumbs.db', os.path.basename(__file__).lower(),
}

PROJECT_ROOT_MARKERS_LOWER = {
    'settings.gradle', 'settings.gradle.kts', 'build.gradle', 'build.gradle.kts',
    'package.json', 'pyproject.toml', 'requirements.txt', 'setup.py',
    'composer.json', 'cargo.toml', 'go.mod', 'pubspec.yaml',
    'platformio.ini', 'cmakelists.txt', 'pom.xml', '.contextignore',
}

BINARY_EXTENSIONS = {
    '.png', '.jpg', '.jpeg', '.gif', '.webp', '.ico', '.bmp', '.tiff', '.tif', '.psd',
    '.mp3', '.wav', '.ogg', '.flac', '.aac', '.m4a', '.mp4', '.mov', '.avi', '.mkv', '.webm',
    '.pdf', '.doc', '.docx', '.xls', '.xlsx', '.ppt', '.pptx',
    '.zip', '.tar', '.gz', '.bz2', '.xz', '.7z', '.rar',
    '.jar', '.war', '.ear', '.apk', '.aab', '.ipa', '.exe', '.dll', '.so', '.dylib',
    '.a', '.lib', '.o', '.obj', '.class', '.dex', '.pyc', '.pyo', '.pyd', '.wasm',
    '.bin', '.elf', '.uf2', '.hex', '.img', '.iso',
    '.pt', '.pth', '.onnx', '.safetensors', '.gguf', '.ckpt', '.h5', '.hdf5', '.pkl', '.pickle', '.npy', '.npz',
    '.sqlite', '.sqlite3', '.db', '.mdb', '.parquet', '.feather', '.arrow',
    '.ttf', '.otf', '.woff', '.woff2', '.eot',
    '.stl', '.3mf', '.step', '.iges', '.fbx', '.blend',
    '.jks', '.keystore', '.p12', '.pfx', '.der',
}

MINIFIED_SUFFIXES = ('.min.js', '.min.css', '.bundle.js', '.chunk.js', '.js.map', '.css.map')

TEST_DIR_NAMES = {
    'test', 'tests', '__tests__', 'spec', 'specs',
    'androidtest', 'unittest', 'unit_tests', 'integration_tests',
    'e2e', 'cypress', 'playwright', 'testfixtures',
}

LOG_DIR_NAMES = {'log', 'logs'}

DOC_EXTENSIONS = {'.md', '.mdx', '.rst', '.adoc', '.asciidoc'}

DATA_EXTENSIONS = {
    '.csv', '.tsv', '.jsonl', '.ndjson', '.svg', '.ipynb', '.arff', '.conllu',
}

MANIFEST_FILENAMES_LOWER = {
    'package.json', 'tsconfig.json', 'jsconfig.json', 'composer.json',
    'pyproject.toml', 'requirements.txt', 'requirements-dev.txt', 'setup.py', 'setup.cfg', 'pipfile',
    'cargo.toml', 'go.mod', 'pubspec.yaml', 'gemfile', 'build.gradle', 'build.gradle.kts',
    'settings.gradle', 'settings.gradle.kts', 'gradle.properties', 'libs.versions.toml',
    'proguard-rules.pro', 'androidmanifest.xml', 'pom.xml',
    'platformio.ini', 'cmakelists.txt', 'makefile', 'gnumakefile', 'justfile',
    'sdkconfig.defaults', 'partitions.csv', 'kconfig', 'kconfig.projbuild',
    'dockerfile', 'docker-compose.yml', 'docker-compose.yaml', 'compose.yml', 'compose.yaml',
    '.gitignore', '.gitattributes', '.editorconfig', '.contextignore',
    '.env.example', '.env.sample', '.env.template',
    'procfile', 'caddyfile', '.htaccess', 'nginx.conf', 'phpunit.xml', 'pytest.ini',
}

SOURCE_CODE_EXTENSIONS = {
    '.kt', '.kts', '.java', '.py', '.pyx', '.pyi',
    '.ts', '.tsx', '.js', '.jsx', '.mjs', '.cjs',
    '.php', '.phtml',
    '.c', '.cpp', '.cc', '.cxx', '.h', '.hpp', '.hh', '.hxx', '.ino', '.s', '.asm', '.ld', '.cmake',
    '.go', '.rs', '.rb', '.swift', '.dart', '.cs', '.fs', '.lua', '.r', '.scala', '.groovy',
    '.sh', '.bash', '.zsh', '.ps1', '.bat', '.cmd',
    '.html', '.htm', '.css', '.scss', '.sass', '.less', '.vue', '.svelte', '.astro',
    '.xml', '.xsl', '.xslt', '.gradle', '.pro', '.aidl',
    '.sql', '.prisma', '.graphql', '.gql', '.proto',
    '.yml', '.yaml', '.toml', '.ini', '.cfg', '.conf', '.properties', '.tf', '.hcl',
    '.jinja', '.jinja2', '.j2', '.twig', '.blade.php',
}

SENSITIVE_FILENAMES_LOWER = {
    '.env', '.env.local', '.env.development', '.env.production', '.env.test', '.env.staging',
    'secrets.properties', 'keystore.properties', 'credentials.json', 'secrets.json',
    'wifi_credentials.h', 'secrets.h', 'credentials.h', 'mqtt_credentials.h', 'config.local.h',
}

SENSITIVE_EXTENSIONS = {'.pem', '.key'}

SECRET_REGEXES = [
    (re.compile(r'(sk-[a-zA-Z0-9]{20,})'), '[REDACTED_OPENAI_KEY]'),
    (re.compile(r'(sk-ant-[a-zA-Z0-9\-_]{20,})'), '[REDACTED_ANTHROPIC_KEY]'),
    (re.compile(r'(AIza[0-9A-Za-z\-_]{35})'), '[REDACTED_GOOGLE_API_KEY]'),
    (re.compile(r'(hf_[A-Za-z0-9]{20,})'), '[REDACTED_HF_TOKEN]'),
    (re.compile(r'(gh[pousr]_[A-Za-z0-9_]{30,})'), '[REDACTED_GITHUB_TOKEN]'),
    (re.compile(r'(AKIA[0-9A-Z]{16})'), '[REDACTED_AWS_ACCESS_KEY]'),
    (re.compile(r'-----BEGIN [A-Z0-9 ]+ PRIVATE KEY-----[\s\S]*?-----END [A-Z0-9 ]+ PRIVATE KEY-----'), '[REDACTED_PRIVATE_KEY]'),
    (re.compile(r'(?i)(\b(?:hmac_secret|storePassword|keyPassword|keystore_password|wifi_pass(?:word)?|mqtt_pass(?:word)?|db_pass(?:word)?|database_password|api_secret|client_secret|jwt_secret|ota_pass(?:word)?|ap_pass(?:word)?|wandb_api_key|openai_api_key|anthropic_api_key|gemini_api_key)\b\s*[=:]\s*)(["\'])([^"\'\r\n]+)(\2)'), r'\1\2[REDACTED]\4'),
    (re.compile(r'(?im)^(\s*(?:hmac_secret|storePassword|keyPassword|keystore_password|wifi_pass(?:word)?|mqtt_pass(?:word)?|db_pass(?:word)?|database_password|api_secret|client_secret|jwt_secret|ota_pass(?:word)?|ap_pass(?:word)?)\s*[=:]\s*)([^\s#\'"][^\r\n#]*)$'), r'\1[REDACTED]'),
]

BASE64_IMAGE_RE = re.compile(r'data:image/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=]{100,}')

C_STYLE_EXTS = {
    '.c', '.cpp', '.cc', '.cxx', '.h', '.hpp', '.hh', '.hxx', '.ino',
    '.java', '.kt', '.kts', '.gradle', '.cs', '.go', '.rs', '.swift', '.dart',
    '.scala', '.groovy', '.css', '.scss', '.less', '.prisma', '.proto',
}
JS_TS_EXTS = {'.ts', '.tsx', '.js', '.jsx', '.mjs', '.cjs'}
PHP_EXTS = {'.php', '.phtml'}
HASH_EXTS = {'.py', '.pyx', '.pyi', '.sh', '.bash', '.zsh', '.rb', '.r', '.toml', '.yaml', '.yml', '.ini', '.cfg', '.conf', '.properties', '.pro', '.tf', '.hcl'}
SQL_EXTS = {'.sql'}
XML_HTML_EXTS = {'.xml', '.html', '.htm', '.xhtml', '.vue', '.svelte', '.astro', '.svg', '.xsl', '.xslt'}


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


def run_cmd_code(cmd, cwd=None, timeout=10):
    try:
        res = subprocess.run(
            cmd, cwd=cwd, capture_output=True, text=True,
            encoding='utf-8', errors='replace', timeout=timeout
        )
        return res.returncode, res.stdout.strip()
    except Exception:
        return -1, ""


def _dir_has_project_marker(directory):
    try:
        for entry in os.listdir(directory):
            low = entry.lower()
            if low in PROJECT_ROOT_MARKERS_LOWER or low.endswith('.sln'):
                return True
    except Exception:
        pass
    return False


def find_project_root(start_dir, force_here=False):
    start_abs = os.path.abspath(start_dir)
    if force_here:
        has_local_git = os.path.exists(os.path.join(start_abs, '.git'))
        return start_abs, has_local_git, "Forced current directory (--here)." if not has_local_git else None

    if os.path.exists(os.path.join(start_abs, '.git')):
        return start_abs, True, None

    top = run_cmd(['git', 'rev-parse', '--show-toplevel'], cwd=start_abs)
    if not top or not os.path.isdir(top):
        return start_abs, False, None

    top_abs = os.path.abspath(top)
    norm_start = os.path.normcase(start_abs)
    norm_top = os.path.normcase(top_abs)
    norm_home = os.path.normcase(os.path.abspath(os.path.expanduser("~")))

    if norm_top == norm_start:
        return top_abs, True, None

    # Reject user home dir, drive root, or parent of home dir
    if (
        norm_top == norm_home
        or os.path.dirname(norm_top) == norm_top
        or norm_top == os.path.normcase(os.path.dirname(norm_home))
    ):
        return start_abs, False, f"Ignored stray parent .git at '{top_abs}'; using current directory."

    # Reject if current directory is git-ignored by that parent repo
    rc, _ = run_cmd_code(['git', 'check-ignore', '-q', '.'], cwd=start_abs)
    if rc == 0:
        return start_abs, False, f"Current directory is ignored by parent .git at '{top_abs}'; using current directory."

    # Reject if parent repo tracks zero files here AND current dir has its own project markers
    tracked_here = run_cmd(['git', 'ls-files', '.'], cwd=start_abs)
    if not tracked_here and _dir_has_project_marker(start_abs):
        return start_abs, False, f"Current directory has project markers and is untracked in '{top_abs}'; using current directory."

    return top_abs, True, None


def detect_project_name(repo_root):
    raw = os.path.basename(os.path.abspath(repo_root)) or "project"
    clean = re.sub(r'[^A-Za-z0-9._-]+', '_', raw).strip('._-')
    return clean or "project"


def is_generated_context_file(file_path, active_output_abs):
    abs_path = os.path.abspath(file_path)
    if abs_path == active_output_abs:
        return True
    name_lower = os.path.basename(abs_path).lower()
    if name_lower == 'project_full_context.txt':
        return True
    if name_lower.endswith('_context.txt'):
        try:
            with open(abs_path, 'rb') as f:
                head = f.read(128).decode('utf-8', errors='ignore').lstrip()
                if head.startswith('<project_context>') or head.startswith('PROJECT CONTEXT FILE:'):
                    return True
        except Exception:
            pass
    return False


def get_git_ignored_paths(repo_root, has_git):
    if not has_git:
        return set()
    out = run_cmd(
        ['git', '-c', 'core.quotepath=false', 'ls-files', '--others', '-i', '--exclude-standard', '--directory'],
        cwd=repo_root
    )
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


def load_ignore_patterns(filepath):
    patterns = []
    if not os.path.isfile(filepath):
        return patterns
    try:
        with open(filepath, 'r', encoding='utf-8', errors='replace') as f:
            for line in f:
                s = line.strip()
                if not s or s.startswith('#') or s.startswith('!'):
                    continue
                patterns.append(s.replace("\\", "/").strip('/'))
    except Exception:
        pass
    return patterns


def is_excluded_path(rel_path_posix, name, extra_excludes, ignore_patterns):
    for ex in extra_excludes:
        if name == ex or rel_path_posix == ex or rel_path_posix.startswith(ex + '/'):
            return True
        if ('*' in ex or '?' in ex) and (fnmatch.fnmatch(rel_path_posix, ex) or fnmatch.fnmatch(name, ex)):
            return True
    for pat in ignore_patterns:
        if '/' in pat:
            if rel_path_posix == pat or rel_path_posix.startswith(pat + '/') or fnmatch.fnmatch(rel_path_posix, pat):
                return True
        else:
            if name == pat or rel_path_posix == pat or rel_path_posix.startswith(pat + '/') or fnmatch.fnmatch(name, pat) or fnmatch.fnmatch(rel_path_posix, f"*/{pat}"):
                return True
    return False


def is_test_path(rel_path_posix, filename):
    parts_lower = [p.lower() for p in rel_path_posix.split('/')[:-1]]
    if any(p in TEST_DIR_NAMES for p in parts_lower):
        return True
    low = filename.lower()
    if low.startswith('test_') and low.endswith('.py'):
        return True
    if any(x in low for x in ('.test.', '.spec.')):
        return True
    stem, ext = os.path.splitext(low)
    if ext in ('.py', '.go', '.c', '.cc', '.cpp') and stem.endswith('_test'):
        return True
    if ext in ('.java', '.kt', '.php') and (stem.endswith('test') or stem.endswith('tests')):
        return True
    return False


def is_log_path(rel_path_posix, filename):
    parts_lower = [p.lower() for p in rel_path_posix.split('/')[:-1]]
    if any(p in LOG_DIR_NAMES for p in parts_lower):
        return True
    low = filename.lower()
    return low.endswith('.log') or '.log.' in low


def is_drawable_or_asset_xml(rel_path_posix, filename):
    low_rel = rel_path_posix.lower()
    low_name = filename.lower()
    if not low_name.endswith('.xml'):
        return False
    return '/res/drawable' in low_rel or '/res/mipmap' in low_rel or low_rel.startswith('res/drawable') or low_rel.startswith('res/mipmap')


def is_binary_file(filepath):
    try:
        with open(filepath, 'rb') as f:
            chunk = f.read(4096)
        if not chunk:
            return False
        if b'\x00' in chunk:
            return True
        text = chunk.decode('utf-8', errors='strict')
        ctrl = sum(1 for ch in text if ord(ch) < 32 and ch not in '\n\r\t\f\b')
        return (ctrl / max(1, len(text))) > 0.10
    except UnicodeDecodeError:
        try:
            chunk[:-4].decode('utf-8', errors='strict')
            return False
        except Exception:
            decoded = chunk.decode('utf-8', errors='replace')
            bad = decoded.count('\ufffd')
            return (bad / max(1, len(decoded))) > 0.05
    except Exception:
        return True


def is_sensitive_file(filename):
    low = filename.lower()
    _, ext = os.path.splitext(low)
    if ext in SENSITIVE_EXTENSIONS:
        return True
    if low in SENSITIVE_FILENAMES_LOWER:
        return True
    if low.startswith('.env.') and low not in MANIFEST_FILENAMES_LOWER:
        return True
    if low.startswith('service-account') and low.endswith('.json'):
        return True
    return False


def sanitize_secrets(content):
    for pattern, replacement in SECRET_REGEXES:
        content = pattern.sub(replacement, content)
    return BASE64_IMAGE_RE.sub('[BASE64_IMAGE_OMITTED]', content)


def redact_sensitive_content(filename, content):
    low = filename.lower()
    if low.endswith(('.pem', '.key')):
        return "[SECURITY NOTICE: Private key/certificate file redacted]"
    if low.endswith(('.h', '.hpp')):
        notice = "// [SECURITY NOTICE: Values in this file have been automatically redacted for AI safety]"
        redacted_lines = [notice]
        define_val_re = re.compile(r'^(\s*#define\s+\w+\s+)(?!//|/\*)(.+)$')
        assign_re = re.compile(r'^([^=]+=\s*)(["\'])([^"\']*)(\2)(.*)$')
        for line in content.splitlines():
            m_def = define_val_re.match(line)
            m_asg = assign_re.match(line)
            if m_def and not m_def.group(2).strip().startswith('//'):
                redacted_lines.append(f'{m_def.group(1)}"[REDACTED]"')
            elif m_asg:
                redacted_lines.append(f'{m_asg.group(1)}{m_asg.group(2)}[REDACTED]{m_asg.group(4)}{m_asg.group(5)}')
            else:
                redacted_lines.append(line)
        return "\n".join(redacted_lines)

    notice = "# [SECURITY NOTICE: Values in this file have been automatically redacted for AI safety]"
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


def _strip_c_family_comments(text, allow_regex_literals=False, allow_php_hash=False, allow_triple_quotes=False, allow_backticks=False):
    out = []
    n = len(text)
    i = 0
    last_sig = ''
    last_word = ''
    regex_prev_chars = set('=(,[;:!&|?{}~^+-*%<>')
    regex_prev_words = {'return', 'case', 'throw', 'typeof', 'void', 'delete', 'in', 'of', 'await', 'yield', 'new', 'else'}

    while i < n:
        ch = text[i]

        if allow_triple_quotes and text[i:i + 3] == '"""':
            end = text.find('"""', i + 3)
            if end == -1:
                out.append(text[i:])
                break
            out.append(text[i:end + 3])
            i = end + 3
            last_sig = '"'
            last_word = ''
            continue

        if ch in ('"', "'"):
            quote = ch
            if quote == "'" and not allow_regex_literals and not allow_php_hash:
                if i + 1 < n and text[i + 1] != '\\':
                    if not (i + 2 < n and text[i + 2] == "'"):
                        out.append(ch)
                        last_sig = ch
                        i += 1
                        continue
            start = i
            i += 1
            while i < n:
                c = text[i]
                if c == '\\':
                    i += 2
                    continue
                if c == quote:
                    i += 1
                    break
                i += 1
            out.append(text[start:i])
            last_sig = quote
            last_word = ''
            continue

        if allow_backticks and ch == '`':
            start = i
            i += 1
            while i < n:
                c = text[i]
                if allow_regex_literals and c == '\\':
                    i += 2
                    continue
                if c == '`':
                    i += 1
                    break
                i += 1
            out.append(text[start:i])
            last_sig = '`'
            last_word = ''
            continue

        if allow_regex_literals and ch == '/' and i + 1 < n and text[i + 1] not in ('/', '*'):
            if last_sig == '' or last_sig in regex_prev_chars or last_word in regex_prev_words:
                start = i
                i += 1
                in_class = False
                closed = False
                while i < n and text[i] != '\n':
                    c = text[i]
                    if c == '\\':
                        i += 2
                        continue
                    if c == '[':
                        in_class = True
                    elif c == ']' and in_class:
                        in_class = False
                    elif c == '/' and not in_class:
                        i += 1
                        closed = True
                        break
                    i += 1
                if closed:
                    while i < n and text[i].isalpha():
                        i += 1
                    out.append(text[start:i])
                    last_sig = '/'
                    last_word = ''
                    continue
                else:
                    out.append(text[start:i])
                    last_sig = '/'
                    last_word = ''
                    continue

        if ch == '/' and i + 1 < n and text[i + 1] == '/':
            i += 2
            while i < n and text[i] != '\n':
                i += 1
            continue

        if ch == '/' and i + 1 < n and text[i + 1] == '*':
            end = text.find('*/', i + 2)
            if end == -1:
                break
            block = text[i:end + 2]
            if '\n' in block:
                out.append('\n')
            elif out and (out[-1][-1:].isalnum() or out[-1][-1:] == '_'):
                out.append(' ')
            i = end + 2
            continue

        if allow_php_hash and ch == '#' and (i + 1 >= n or text[i + 1] != '['):
            i += 1
            while i < n and text[i] != '\n':
                i += 1
            continue

        out.append(ch)
        if not ch.isspace():
            if ch.isalnum() or ch == '_':
                last_word = (last_word + ch) if (last_sig.isalnum() or last_sig == '_') else ch
            else:
                last_word = ''
            last_sig = ch
        i += 1

    return ''.join(out)


def _strip_python_comments(text):
    out = []
    n = len(text)
    i = 0
    while i < n:
        ch = text[i]
        if text[i:i + 3] in ('"""', "'''"):
            quote = text[i:i + 3]
            start = i
            i += 3
            while i < n:
                if text[i] == '\\':
                    i += 2
                    continue
                if text[i:i + 3] == quote:
                    i += 3
                    break
                i += 1
            out.append(text[start:i])
            continue
        if ch in ('"', "'"):
            quote = ch
            start = i
            i += 1
            while i < n:
                if text[i] == '\\':
                    i += 2
                    continue
                if text[i] == quote:
                    i += 1
                    break
                if text[i] == '\n':
                    i += 1
                    break
                i += 1
            out.append(text[start:i])
            continue
        if ch == '#':
            if i == 0 and i + 1 < n and text[i + 1] == '!':
                end = text.find('\n', i)
                if end == -1:
                    out.append(text[i:])
                    break
                out.append(text[i:end])
                i = end
                continue
            while i < n and text[i] != '\n':
                i += 1
            continue
        out.append(ch)
        i += 1
    return ''.join(out)


def _strip_hash_config_comments(text):
    out = []
    n = len(text)
    i = 0
    while i < n:
        ch = text[i]
        if ch in ('"', "'"):
            quote = ch
            start = i
            i += 1
            while i < n:
                if text[i] == '\\' and quote == '"':
                    i += 2
                    continue
                if text[i] == quote:
                    i += 1
                    break
                i += 1
            out.append(text[start:i])
            continue
        if ch == '#':
            if i == 0 and i + 1 < n and text[i + 1] == '!':
                end = text.find('\n', i)
                if end == -1:
                    out.append(text[i:])
                    break
                out.append(text[i:end])
                i = end
                continue
            prev = text[i - 1] if i > 0 else '\n'
            if prev in ('\n', ' ', '\t'):
                while i < n and text[i] != '\n':
                    i += 1
                continue
        out.append(ch)
        i += 1
    return ''.join(out)


def _strip_sql_comments(text):
    out = []
    n = len(text)
    i = 0
    while i < n:
        ch = text[i]
        if ch in ("'", '"', '`'):
            quote = ch
            start = i
            i += 1
            while i < n:
                if text[i] == '\\':
                    i += 2
                    continue
                if text[i] == quote:
                    if i + 1 < n and text[i + 1] == quote:
                        i += 2
                        continue
                    i += 1
                    break
                i += 1
            out.append(text[start:i])
            continue
        if ch == '-' and i + 1 < n and text[i + 1] == '-':
            while i < n and text[i] != '\n':
                i += 1
            continue
        if ch == '/' and i + 1 < n and text[i + 1] == '*':
            if i + 2 < n and text[i + 2] == '!':
                out.append(ch)
                i += 1
                continue
            end = text.find('*/', i + 2)
            if end == -1:
                break
            if '\n' in text[i:end + 2]:
                out.append('\n')
            i = end + 2
            continue
        out.append(ch)
        i += 1
    return ''.join(out)


def _strip_xml_comments(text):
    out = []
    n = len(text)
    i = 0
    while i < n:
        if text[i:i + 9] == '<![CDATA[':
            end = text.find(']]>', i + 9)
            if end == -1:
                out.append(text[i:])
                break
            out.append(text[i:end + 3])
            i = end + 3
            continue
        ch = text[i]
        if ch in ('"', "'"):
            quote = ch
            start = i
            i += 1
            while i < n and text[i] != quote:
                i += 1
            if i < n:
                i += 1
            out.append(text[start:i])
            continue
        if text[i:i + 4] == '<!--':
            end = text.find('-->', i + 4)
            if end == -1:
                break
            if '\n' in text[i:end + 3]:
                out.append('\n')
            i = end + 3
            continue
        out.append(ch)
        i += 1
    return ''.join(out)


def strip_comments(filename, content):
    low = filename.lower()
    _, ext = os.path.splitext(low)
    if ext in DOC_EXTENSIONS or ext in DATA_EXTENSIONS or ext in ('.txt', '.json'):
        if low != 'tsconfig.json' and not low.endswith('.jsonc'):
            return content

    if ext in JS_TS_EXTS or low == 'tsconfig.json' or ext == '.jsonc':
        stripped = _strip_c_family_comments(content, allow_regex_literals=True, allow_backticks=True)
    elif ext in PHP_EXTS:
        stripped = _strip_c_family_comments(content, allow_php_hash=True)
    elif ext in C_STYLE_EXTS:
        stripped = _strip_c_family_comments(
            content,
            allow_triple_quotes=(ext in ('.kt', '.kts', '.scala', '.groovy')),
            allow_backticks=(ext in ('.go', '.kt', '.kts', '.groovy')),
        )
    elif ext in ('.py', '.pyx', '.pyi'):
        stripped = _strip_python_comments(content)
    elif ext in SQL_EXTS:
        stripped = _strip_sql_comments(content)
    elif ext in XML_HTML_EXTS:
        stripped = _strip_xml_comments(content)
    elif ext in HASH_EXTS or low in ('dockerfile', 'makefile', 'gnumakefile', 'justfile', '.gitignore', '.gitattributes', '.editorconfig', '.contextignore') or low.startswith(('dockerfile.', '.env')):
        stripped = _strip_hash_config_comments(content)
    else:
        return content

    cleaned_lines = [line.rstrip() for line in stripped.splitlines()]
    compact = []
    blank_run = 0
    for line in cleaned_lines:
        if line == '':
            blank_run += 1
            if blank_run <= 1:
                compact.append(line)
        else:
            blank_run = 0
            compact.append(line)
    return "\n".join(compact).strip('\n')


def classify_file(rel_path_posix, filename, file_size, include_tests, include_logs):
    low_name = filename.lower()
    _, ext = os.path.splitext(low_name)

    if low_name.endswith(MINIFIED_SUFFIXES):
        return 'omit_minified', f'minified/sourcemap ({file_size / 1024:.1f}KB)', 9
    if ext in BINARY_EXTENSIONS:
        return 'omit_binary', f'binary ({file_size / 1024:.1f}KB)', 9
    if not include_tests and is_test_path(rel_path_posix, filename):
        return 'omit_test', f'test ({file_size / 1024:.1f}KB)', 9
    if not include_logs and is_log_path(rel_path_posix, filename):
        return 'omit_log', f'log ({file_size / 1024:.1f}KB)', 9

    if file_size == 0:
        return 'omit_empty', 'empty (0B)', 9

    is_doc = (
        ext in DOC_EXTENSIONS
        or low_name.startswith('readme')
        or low_name.startswith('license')
        or rel_path_posix.lower().startswith('docs/')
        or '/docs/' in rel_path_posix.lower()
    )
    if is_doc:
        return 'doc', 'doc', 0

    if is_sensitive_file(filename):
        return 'sensitive', 'sensitive', 1

    if low_name in MANIFEST_FILENAMES_LOWER or low_name.startswith(('dockerfile', 'requirements', '.env')):
        return 'manifest', 'manifest', 1

    if is_drawable_or_asset_xml(rel_path_posix, filename):
        return 'preview', 'drawable/resource XML', 5

    if ext in DATA_EXTENSIONS:
        if file_size <= SMALL_DATA_FULL_KB * 1024:
            return 'data_small', 'small data', 4
        return 'preview', f'data ({ext or "unknown"})', 5

    if ext == '.json' or ext == '.jsonc':
        if file_size <= SMALL_DATA_FULL_KB * 1024:
            return 'config', 'json config', 1
        return 'preview', 'large JSON', 5

    is_schema = (
        ext in ('.sql', '.prisma', '.proto', '.graphql', '.gql')
        or 'schema' in low_name
        or 'openapi' in low_name
        or 'swagger' in low_name
        or rel_path_posix.lower().startswith('api/')
    )
    if is_schema:
        return 'schema', 'schema/contract', 2

    if ext in SOURCE_CODE_EXTENSIONS:
        return 'source', 'source', 3

    if file_size <= SMALL_DATA_FULL_KB * 1024:
        return 'unknown_small', 'unknown text (small)', 4
    return 'preview', f'unknown text ({ext or "no-ext"})', 5


def detect_tech_stacks(file_records):
    stacks = set()
    names = {r[2].lower() for r in file_records}
    exts = {os.path.splitext(r[2].lower())[1] for r in file_records}
    paths = [r[1].lower() for r in file_records]

    if 'androidmanifest.xml' in names or 'build.gradle.kts' in names or 'build.gradle' in names:
        stacks.add('Android / Gradle')
    if '.kt' in exts or '.kts' in exts:
        stacks.add('Kotlin')
    if '.java' in exts:
        stacks.add('Java')
    if 'platformio.ini' in names or '.ino' in exts or 'sdkconfig.defaults' in names:
        stacks.add('ESP32 / Embedded')
    if any(e in exts for e in ('.c', '.cpp', '.cc', '.h', '.hpp')):
        stacks.add('C/C++')
    if '.ts' in exts or '.tsx' in exts:
        stacks.add('TypeScript')
    elif '.js' in exts or '.jsx' in exts or 'package.json' in names:
        stacks.add('JavaScript / Node')
    if '.php' in exts or 'composer.json' in names:
        stacks.add('PHP')
    if '.py' in exts or 'pyproject.toml' in names or 'requirements.txt' in names:
        stacks.add('Python')
    if '.sql' in exts or '.prisma' in exts:
        stacks.add('SQL / Databases')
    if '.jsonl' in exts or '.ipynb' in exts or any('tokenizer' in n for n in names):
        stacks.add('NLP / ML Tuning')
    if '.xml' in exts:
        stacks.add('XML')
    if any(n.startswith('dockerfile') or 'docker-compose' in n for n in names):
        stacks.add('Docker')
    if '.go' in exts:
        stacks.add('Go')
    if '.rs' in exts:
        stacks.add('Rust')
    if '.dart' in exts or 'pubspec.yaml' in names:
        stacks.add('Dart / Flutter')
    if any('/api/' in p or p.startswith('api/') for p in paths) or '.proto' in exts or '.graphql' in exts:
        stacks.add('API / Contracts')

    return sorted(stacks)


def _cap_line(line, max_chars=MAX_LINE_CHARS_IN_PREVIEW):
    if len(line) <= max_chars:
        return line
    return line[:max_chars] + f" ... [line truncated, {len(line)} chars]"


def read_preview_snippet(file_path, filename, file_size, preview_lines, keep_comments, reason):
    size_kb = file_size / 1024.0
    if file_size <= LARGE_READ_GUARD_BYTES:
        with open(file_path, 'rb') as f:
            raw = f.read().decode('utf-8', errors='replace')
        raw = raw.replace('\r\n', '\n').replace('\r', '\n')
        raw = sanitize_secrets(raw)
        if not keep_comments:
            raw = strip_comments(filename, raw)
        lines = raw.splitlines()
        total_lines_info = f" of {len(lines)} lines"
    else:
        with open(file_path, 'rb') as f:
            raw = f.read(32 * 1024).decode('utf-8', errors='replace')
        raw = raw.replace('\r\n', '\n').replace('\r', '\n')
        raw = sanitize_secrets(raw)
        lines = raw.splitlines()
        total_lines_info = "+"

    picked = []
    used_bytes = 0
    for line in lines[:preview_lines]:
        capped = _cap_line(line)
        b = len(capped.encode('utf-8')) + 1
        if used_bytes + b > MAX_PREVIEW_BYTES and picked:
            break
        picked.append(capped)
        used_bytes += b

    if len(lines) <= len(picked) and file_size <= LARGE_READ_GUARD_BYTES and used_bytes <= MAX_PREVIEW_BYTES:
        return "\n".join(picked), len(picked), 'full'

    header = f"[PREVIEW ({reason}): first {len(picked)}{total_lines_info} ({size_kb:.1f} KB) — ask for full file or inner search if needed]"
    return header + "\n" + "\n".join(picked), len(picked) + 1, 'preview'


def read_and_process_file(file_path, filename, category, max_bytes, preview_lines, head_lines, tail_lines, keep_comments, preview_reason):
    file_size = os.path.getsize(file_path)

    if category == 'preview':
        return read_preview_snippet(file_path, filename, file_size, preview_lines, keep_comments, preview_reason)

    is_sensitive = (category == 'sensitive')
    eff_max_bytes = max(max_bytes, 128 * 1024) if category == 'doc' else max_bytes

    if file_size > LARGE_READ_GUARD_BYTES:
        with open(file_path, 'rb') as f:
            head_raw = f.read(16 * 1024).decode('utf-8', errors='replace')
            try:
                f.seek(max(0, file_size - 8 * 1024))
                tail_raw = f.read().decode('utf-8', errors='replace')
                nl = tail_raw.find('\n')
                if nl != -1:
                    tail_raw = tail_raw[nl + 1:]
            except Exception:
                tail_raw = ""
        head_raw = sanitize_secrets(head_raw.replace('\r\n', '\n').replace('\r', '\n'))
        tail_raw = sanitize_secrets(tail_raw.replace('\r\n', '\n').replace('\r', '\n'))
        if not keep_comments and not is_sensitive:
            head_raw = strip_comments(filename, head_raw)
            tail_raw = strip_comments(filename, tail_raw)
        h_lines = [_cap_line(l, 500) for l in head_raw.splitlines()[:head_lines]]
        t_lines = [_cap_line(l, 500) for l in tail_raw.splitlines()[-tail_lines:]]
        size_kb = file_size / 1024.0
        marker = f"\n[... TRUNCATED: showing first {len(h_lines)} and last {len(t_lines)} lines ({size_kb:.1f} KB) — ask for full file or inner search if needed ...]\n"
        content = "\n".join(h_lines) + marker + "\n".join(t_lines)
        return content, content.count('\n') + 1, 'truncated'

    with open(file_path, 'rb') as f:
        content = f.read().decode('utf-8', errors='replace')

    content = content.replace('\r\n', '\n').replace('\r', '\n')

    if is_sensitive:
        content = redact_sensitive_content(filename, content)
        return content, content.count('\n') + 1 if content else 0, 'redacted'

    content = sanitize_secrets(content)
    if not keep_comments:
        content = strip_comments(filename, content)

    encoded_len = len(content.encode('utf-8'))
    if encoded_len <= eff_max_bytes:
        return content, content.count('\n') + 1 if content else 0, 'full'

    lines = content.splitlines()
    total_lines = len(lines)
    h_lines = []
    t_lines = []
    budget = 0
    for l in lines[:head_lines]:
        cl = _cap_line(l, 500)
        b = len(cl.encode('utf-8')) + 1
        if budget + b > int(MAX_TRUNCATED_BYTES * 0.7) and h_lines:
            break
        h_lines.append(cl)
        budget += b

    if total_lines > len(h_lines):
        rem_start = max(len(h_lines), total_lines - tail_lines)
        for l in lines[rem_start:]:
            cl = _cap_line(l, 500)
            b = len(cl.encode('utf-8')) + 1
            if budget + b > MAX_TRUNCATED_BYTES and t_lines:
                break
            t_lines.append(cl)
            budget += b

    size_kb = file_size / 1024.0
    marker = f"\n[... TRUNCATED: showing first {len(h_lines)} and last {len(t_lines)} of {total_lines} lines ({size_kb:.1f} KB on disk) — ask for full file or inner search if needed ...]\n"
    final_content = "\n".join(h_lines) + marker + ("\n".join(t_lines) if t_lines else "")
    return final_content, final_content.count('\n') + 1, 'truncated'


def select_target_paths(repo_root, project_name, git_ignored, ignore_patterns):
    try:
        entries = sorted(os.listdir(repo_root), key=str.lower)
        subdirs = [
            d for d in entries
            if os.path.isdir(os.path.join(repo_root, d))
            and d.lower() not in IGNORE_DIRS
            and not d.startswith('.')
            and not is_git_ignored(d, git_ignored)
            and not is_excluded_path(d, d, set(), ignore_patterns)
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
    options[full_key] = ("Full Project (All roots except ignored)", repo_root)

    print(f"\n[{project_name}] Select target folder(s) (comma-separated allowed, e.g. 1,2):")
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


def get_repo_and_git_context(repo_root, has_git, use_gh=True, root_notice=None):
    if not has_git:
        msg = "Not a Git repository (no local .git in project root)."
        if root_notice:
            msg += f"\nNote: {root_notice}"
        return msg

    print("Fetching Git & GitHub metadata...")
    lines = []

    branch = run_cmd(['git', 'rev-parse', '--abbrev-ref', 'HEAD'], cwd=repo_root)
    if branch:
        lines.append(f"Active Git Branch: {branch}")

        status = run_cmd(['git', '-c', 'core.quotepath=false', 'status', '--short'], cwd=repo_root)
        if status:
            status_lines = status.splitlines()
            lines.append("\nUncommitted Working Tree Changes (git status):")
            for s_line in status_lines[:25]:
                lines.append(f"  {s_line}")
            if len(status_lines) > 25:
                lines.append(f"  ... ({len(status_lines) - 25} more modified/untracked files)")
        else:
            lines.append("Working Tree Status: Clean")

        diff_stat = run_cmd(['git', '-c', 'core.quotepath=false', 'diff', '--stat', 'HEAD'], cwd=repo_root)
        if diff_stat:
            lines.append("\nUncommitted Diff Summary (git diff --stat HEAD):")
            for d_line in diff_stat.splitlines()[:25]:
                lines.append(f"  {d_line}")

        log = run_cmd(['git', 'log', '-n', '8', '--oneline', '--decorate'], cwd=repo_root)
        if log:
            lines.append("\nRecent Commits (git log):")
            for l_line in log.splitlines():
                lines.append(f"  {l_line}")

    if use_gh:
        gh_out = run_cmd(
            ['gh', 'repo', 'view', '--json', 'name,description,url,homepageUrl,visibility,defaultBranchRef,repositoryTopics,languages'],
            cwd=repo_root,
            timeout=4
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

    return "\n".join(lines) if lines else "No Git or GitHub metadata available."


def collect_all_entries(repo_root, target_paths, git_ignored, extra_excludes, ignore_patterns, active_output_abs):
    collected = []
    seen = set()

    def try_add(file_path):
        abs_path = os.path.abspath(file_path)
        if abs_path in seen:
            return
        filename = os.path.basename(abs_path)
        if filename.lower() in IGNORE_FILES_LOWER or is_generated_context_file(abs_path, active_output_abs):
            return
        rel_posix = os.path.relpath(abs_path, repo_root).replace("\\", "/")
        if is_git_ignored(rel_posix, git_ignored):
            return
        seen.add(abs_path)
        excluded = is_excluded_path(rel_posix, filename, extra_excludes, ignore_patterns)
        collected.append((abs_path, rel_posix, filename, excluded))

    for target in target_paths:
        if os.path.isfile(target):
            try_add(target)
            continue

        for root, dirs, files in os.walk(target):
            next_dirs = []
            for d in sorted(dirs, key=str.lower):
                if d.lower() in IGNORE_DIRS:
                    continue
                d_rel = os.path.relpath(os.path.join(root, d), repo_root).replace("\\", "/")
                if is_git_ignored(d_rel, git_ignored):
                    continue
                next_dirs.append(d)
            dirs[:] = next_dirs

            for f in sorted(files, key=str.lower):
                try_add(os.path.join(root, f))

    collected.sort(key=lambda item: item[1].lower())
    return collected


def build_annotated_tree(repo_root, target_paths, is_full_project, git_ignored, extra_excludes, ignore_patterns, active_output_abs, file_status_tags):
    tree_lines = []

    def count_files_quick(dir_path):
        total = 0
        for r, ds, fs in os.walk(dir_path):
            ds[:] = [d for d in ds if d.lower() not in IGNORE_DIRS]
            total += len(fs)
        return total

    def walk_tree(dir_path, prefix=""):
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
            if os.path.isdir(full_path):
                if entry.lower() in IGNORE_DIRS:
                    continue
                excluded = is_excluded_path(rel_posix, entry, extra_excludes, ignore_patterns)
                valid_entries.append((entry, full_path, rel_posix, True, excluded))
            else:
                if entry.lower() in IGNORE_FILES_LOWER or is_generated_context_file(full_path, active_output_abs):
                    continue
                valid_entries.append((entry, full_path, rel_posix, False, False))

        for idx, (name, full_path, rel_posix, is_dir, is_excl_dir) in enumerate(valid_entries):
            is_last = (idx == len(valid_entries) - 1)
            connector = "└── " if is_last else "├── "
            if is_dir:
                if is_excl_dir:
                    cnt = count_files_quick(full_path)
                    tree_lines.append(f"{prefix}{connector}{name}/ [EXCLUDED: {cnt} files]")
                else:
                    tree_lines.append(f"{prefix}{connector}{name}/")
                    next_prefix = prefix + ("    " if is_last else "│   ")
                    walk_tree(full_path, next_prefix)
            else:
                tag = file_status_tags.get(rel_posix, "")
                suffix = f" [{tag}]" if tag else ""
                tree_lines.append(f"{prefix}{connector}{name}{suffix}")

    root_name = os.path.basename(os.path.abspath(repo_root)) or repo_root
    tree_lines.append(f"{root_name}/")

    if is_full_project:
        walk_tree(repo_root)
    else:
        for idx, t in enumerate(target_paths):
            rel_posix = os.path.relpath(t, repo_root).replace("\\", "/")
            is_last = (idx == len(target_paths) - 1)
            connector = "└── " if is_last else "├── "
            if os.path.isdir(t):
                tree_lines.append(f"{connector}{rel_posix}/")
                walk_tree(t, "    " if is_last else "│   ")
            else:
                tag = file_status_tags.get(rel_posix, "")
                suffix = f" [{tag}]" if tag else ""
                tree_lines.append(f"{connector}{rel_posix}{suffix}")

    return "\n".join(tree_lines)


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
        description="Aggregate any repository into a compact, LLM-ready context file."
    )
    parser.add_argument("-t", "--target", nargs="+", help="Target directory or file path(s) relative to project root")
    parser.add_argument("-e", "--exclude", nargs="*", default=[], help="Extra directory/file paths or globs to exclude")
    parser.add_argument("--here", action="store_true", help="Force current working directory as project root (ignore parent .git)")
    parser.add_argument("--no-docs", action="store_true", help="Exclude docs/ if you want to save tokens")
    parser.add_argument("--include-tests", action="store_true", help="Include test file contents (omitted by default)")
    parser.add_argument("--include-logs", action="store_true", help="Include log file contents (omitted by default)")
    parser.add_argument("--keep-comments", action="store_true", help="Keep source code comments (stripped by default)")
    parser.add_argument("--no-gh", action="store_true", help="Skip GitHub CLI (gh) metadata lookup")
    parser.add_argument("--note", default="", help="Optional inline human context note to prepend")
    parser.add_argument("-o", "--output", default=None, help="Output file path (default: <project_name>_context.txt)")
    parser.add_argument("-m", "--max-size", type=int, default=DEFAULT_MAX_FILE_SIZE_KB, help=f"Max size per full code file in KB after comment stripping (default: {DEFAULT_MAX_FILE_SIZE_KB})")
    parser.add_argument("--preview-lines", type=int, default=DEFAULT_PREVIEW_LINES, help=f"Lines shown for data/unknown file previews (default: {DEFAULT_PREVIEW_LINES})")
    parser.add_argument("-f", "--format", choices=["xml", "text"], default="xml", help="Output format: 'xml' or 'text'")
    parser.add_argument("-c", "--clipboard", action="store_true", help="Copy generated context to clipboard")
    return parser.parse_args()


def main():
    args = parse_args()
    max_file_size_bytes = args.max_size * 1024

    repo_root, has_git, root_notice = find_project_root(os.getcwd(), force_here=args.here)
    project_name = detect_project_name(repo_root)
    output_file = args.output or f"{project_name}_context.txt"
    active_output_abs = os.path.abspath(output_file)

    git_ignored = get_git_ignored_paths(repo_root, has_git)
    ignore_patterns = load_ignore_patterns(os.path.join(repo_root, '.contextignore'))
    if not has_git:
        ignore_patterns.extend(load_ignore_patterns(os.path.join(repo_root, '.gitignore')))

    extra_excludes = {p.replace("\\", "/").strip("/") for p in args.exclude if p.strip()}
    if args.no_docs:
        extra_excludes.add("docs")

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
        target_paths, is_full_project = select_target_paths(repo_root, project_name, git_ignored, ignore_patterns)

    scope_label = "FULL PROJECT" if is_full_project else ", ".join(
        os.path.relpath(p, repo_root).replace("\\", "/") for p in target_paths
    )
    print(f"\nProject        : {project_name}")
    print(f"Repository Root: {repo_root}")
    if root_notice:
        print(f"Notice         : {root_notice}")
    print(f"Selected Scope : {scope_label}")
    if extra_excludes:
        print(f"Extra Excludes : {', '.join(sorted(extra_excludes))}")
    if ignore_patterns:
        print(f"Ignore Rules   : {len(ignore_patterns)} patterns loaded")
    if git_ignored:
        print(f"Gitignore Rules: {len(git_ignored)} paths loaded")

    all_entries = collect_all_entries(
        repo_root, target_paths, git_ignored, extra_excludes, ignore_patterns, active_output_abs
    )
    detected_stacks = detect_tech_stacks(all_entries)

    human_note_parts = []
    ai_note_path = os.path.join(repo_root, '.ai-context.md')
    if os.path.isfile(ai_note_path):
        try:
            with open(ai_note_path, 'r', encoding='utf-8', errors='replace') as f:
                txt = f.read().strip()
                if txt:
                    human_note_parts.append(txt)
        except Exception:
            pass
    if args.note.strip():
        human_note_parts.append(args.note.strip())

    included_items = []
    omitted_manifest = defaultdict(list)
    file_status_tags = {}

    for abs_path, rel_posix, filename, is_excl in all_entries:
        if is_excl:
            file_status_tags[rel_posix] = "EXCLUDED"
            omitted_manifest["Excluded by rules"].append(rel_posix)
            continue

        file_size = os.path.getsize(abs_path)
        category, reason, tier = classify_file(
            rel_posix, filename, file_size, args.include_tests, args.include_logs
        )

        if category == 'omit_test':
            file_status_tags[rel_posix] = "TEST - omitted"
            omitted_manifest["Tests (omitted by default; ask if needed)"].append(f"{rel_posix} ({reason})")
            continue
        if category == 'omit_log':
            file_status_tags[rel_posix] = "LOG - omitted"
            omitted_manifest["Logs (omitted by default; ask if needed)"].append(f"{rel_posix} ({reason})")
            continue
        if category == 'omit_minified':
            file_status_tags[rel_posix] = "MINIFIED - omitted"
            omitted_manifest["Minified / Source maps"].append(f"{rel_posix} ({reason})")
            continue
        if category == 'omit_binary':
            file_status_tags[rel_posix] = f"BINARY, {file_size / 1024:.1f}KB"
            omitted_manifest["Binary / Media / Weights"].append(f"{rel_posix} ({reason})")
            continue
        if category == 'omit_empty':
            file_status_tags[rel_posix] = "EMPTY"
            omitted_manifest["Empty files"].append(rel_posix)
            continue

        if is_binary_file(abs_path):
            file_status_tags[rel_posix] = f"BINARY, {file_size / 1024:.1f}KB"
            omitted_manifest["Binary (detected by content)"].append(f"{rel_posix} ({file_size / 1024:.1f}KB)")
            continue

        included_items.append((tier, rel_posix, abs_path, filename, category, reason, file_size))

    included_items.sort(key=lambda x: (x[0], x[1].lower()))

    processed_files = []
    module_chars = defaultdict(int)
    file_stats = []
    counts = defaultdict(int)

    print(f"Processing {len(included_items)} text files (comments {'kept' if args.keep_comments else 'stripped'}, code cap {args.max_size}KB)...")
    for tier, rel_posix, abs_path, filename, category, reason, file_size in included_items:
        try:
            content, line_count, mode = read_and_process_file(
                abs_path, filename, category, max_file_size_bytes,
                args.preview_lines, DEFAULT_HEAD_LINES, DEFAULT_TAIL_LINES,
                args.keep_comments, reason
            )
            if mode == 'preview':
                file_status_tags[rel_posix] = f"PREVIEW, {file_size / 1024:.1f}KB"
                omitted_manifest["Preview-only (large/data/unknown — ask for full file or inner search)"].append(
                    f"{rel_posix} ({file_size / 1024:.1f}KB, {reason})"
                )
            elif mode == 'truncated':
                file_status_tags[rel_posix] = f"TRUNCATED, {file_size / 1024:.1f}KB"
                omitted_manifest["Truncated large files (head+tail shown — ask for full file or inner search)"].append(
                    f"{rel_posix} ({file_size / 1024:.1f}KB)"
                )
            elif mode == 'redacted':
                file_status_tags[rel_posix] = "REDACTED"

            counts[mode] += 1
            processed_files.append((rel_posix, content, line_count, file_size / 1024.0, mode))
            top_mod = rel_posix.split('/')[0] if '/' in rel_posix else '(root)'
            module_chars[top_mod] += len(content)
            file_stats.append((rel_posix, len(content), line_count, mode))
            tag_print = f" [{mode.upper()}]" if mode != 'full' else ""
            print(f"  Processed: {rel_posix}{tag_print}")
        except Exception as e:
            print(f"  Error reading {rel_posix}: {e}")

    print("Generating annotated directory tree...")
    tree = build_annotated_tree(
        repo_root, target_paths, is_full_project, git_ignored,
        extra_excludes, ignore_patterns, active_output_abs, file_status_tags
    )
    repo_info = get_repo_and_git_context(repo_root, has_git=has_git, use_gh=not args.no_gh, root_notice=root_notice)

    manifest_lines = []
    for group_name, entries in omitted_manifest.items():
        manifest_lines.append(f"{group_name} ({len(entries)}):")
        for item in entries[:40]:
            manifest_lines.append(f"  - {item}")
        if len(entries) > 40:
            manifest_lines.append(f"  - ... (+{len(entries) - 40} more, see directory_tree)")
    manifest_text = "\n".join(manifest_lines) if manifest_lines else "None (all discovered files included in full)."

    stack_str = ", ".join(detected_stacks) if detected_stacks else "General"
    comments_note = "Comments preserved." if args.keep_comments else "Code comments have been stripped to reduce token noise."

    with open(output_file, 'w', encoding='utf-8', newline='\n') as outfile:
        if args.format == "xml":
            outfile.write("<project_context>\n")
            outfile.write("<system_instructions>\n")
            outfile.write(f"You are analyzing a snapshot of '{project_name}' (Detected stack: {stack_str}).\n")
            outfile.write("Files are ordered architecturally: docs -> manifests/configs -> schemas/contracts -> source code -> previews.\n")
            outfile.write(f"Note: {comments_note} Sensitive credentials are replaced with [REDACTED].\n")
            outfile.write("Instructions:\n")
            outfile.write("1. Read <repository_metadata>, <directory_tree>, and <omitted_files_manifest> first to understand full project scope and what was omitted/previewed.\n")
            outfile.write("2. Do NOT assume omitted tests, logs, binaries, or previewed data files do not exist—they are listed in the manifest/tree.\n")
            outfile.write("3. For files marked preview=\"true\" or truncated=\"true\", only representative lines are shown; ask for the full file or specific search if needed.\n")
            outfile.write("4. Identify architectural relationships, mismatches, or missing context, and ask targeted clarifying questions before making assumptions.\n")
            outfile.write("</system_instructions>\n\n")

            if human_note_parts:
                outfile.write("<author_notes>\n")
                outfile.write("\n---\n".join(human_note_parts) + "\n")
                outfile.write("</author_notes>\n\n")

            outfile.write("<repository_metadata>\n")
            outfile.write(f"Project: {project_name}\n")
            outfile.write(f"Generated: {datetime.now().isoformat(timespec='seconds')}\n")
            outfile.write(f"Scope: {scope_label}\n")
            outfile.write(f"Detected Stack: {stack_str}\n")
            if extra_excludes:
                outfile.write(f"Excluded: {', '.join(sorted(extra_excludes))}\n")
            outfile.write(repo_info + "\n")
            outfile.write("</repository_metadata>\n\n")

            outfile.write("<directory_tree>\n")
            outfile.write(tree + "\n")
            outfile.write("</directory_tree>\n\n")

            outfile.write("<omitted_files_manifest>\n")
            outfile.write(manifest_text + "\n")
            outfile.write("</omitted_files_manifest>\n\n")

            outfile.write("<files>\n")
            for rel_posix, content, line_count, size_kb, mode in processed_files:
                attrs = [f'path="{rel_posix}"', f'lines="{line_count}"', f'size_kb="{size_kb:.1f}"']
                if mode == 'truncated':
                    attrs.append('truncated="true"')
                elif mode == 'preview':
                    attrs.append('preview="true"')
                elif mode == 'redacted':
                    attrs.append('redacted="true"')

                safe_content = content.replace("</file>", "&lt;/file&gt;") if "</file>" in content else content
                outfile.write(f'\n<file {" ".join(attrs)}>\n')
                outfile.write(safe_content)
                if safe_content and not safe_content.endswith('\n'):
                    outfile.write('\n')
                outfile.write("</file>\n")
            outfile.write("\n</files>\n\n")

            outfile.write("<closing_summary>\n")
            outfile.write(f"Project '{project_name}' | Stack: {stack_str}\n")
            outfile.write(f"Included: {len(processed_files)} files (full={counts['full']}, preview={counts['preview']}, truncated={counts['truncated']}, redacted={counts['redacted']}).\n")
            outfile.write("Before writing code, summarize your understanding of the structure, highlight any gaps/mismatches, and tell me if you need full versions or inner searches of any previewed/truncated/omitted files.\n")
            outfile.write("</closing_summary>\n")
            outfile.write("</project_context>\n")
        else:
            outfile.write(f"PROJECT CONTEXT FILE: {project_name}\n")
            outfile.write(f"Detected Stack: {stack_str} | {comments_note}\n\n")
            if human_note_parts:
                outfile.write("AUTHOR NOTES:\n" + "=" * 30 + "\n" + "\n---\n".join(human_note_parts) + "\n" + "=" * 30 + "\n\n")
            outfile.write("REPOSITORY & GIT CONTEXT:\n" + "=" * 30 + "\n")
            outfile.write(f"Scope: {scope_label}\n" + repo_info + "\n" + "=" * 30 + "\n\n")
            outfile.write("PROJECT DIRECTORY STRUCTURE:\n" + "=" * 30 + "\n" + tree + "\n" + "=" * 30 + "\n\n")
            outfile.write("OMITTED & PREVIEWED FILES:\n" + "=" * 30 + "\n" + manifest_text + "\n" + "=" * 30 + "\n\n")
            outfile.write("FILE CONTENTS:\n" + "=" * 30 + "\n")
            for rel_posix, content, line_count, size_kb, mode in processed_files:
                outfile.write(f"\n\n--- FILE: {rel_posix} (Mode: {mode}, Lines: {line_count}, Size: {size_kb:.1f}KB) ---\n")
                outfile.write(content)
                outfile.write(f"\n--- END OF FILE: {rel_posix} ---\n")

    total_size_bytes = os.path.getsize(output_file)
    est_tokens = total_size_bytes // 4

    print("\n" + "=" * 55)
    print("CONTEXT GENERATION COMPLETE")
    print("=" * 55)
    print(f"Output File       : {active_output_abs}")
    print(f"Detected Stack    : {stack_str}")
    print(f"Scope             : {scope_label}")
    print(f"Files Processed   : {len(processed_files)} (full={counts['full']}, preview={counts['preview']}, truncated={counts['truncated']}, redacted={counts['redacted']})")
    print(f"Omitted Groups    : " + (", ".join(f"{k.split(' (')[0]}={len(v)}" for k, v in omitted_manifest.items() if 'Preview' not in k and 'Truncated' not in k) or "None"))
    print(f"Total Output Size : {total_size_bytes / 1024:.1f} KB")
    print(f"Estimated Tokens  : ~{est_tokens:,} tokens")

    if module_chars:
        print("\nToken Weight by Top-Level Folder:")
        for mod, chars in sorted(module_chars.items(), key=lambda x: x[1], reverse=True)[:8]:
            pct = (chars / max(1, sum(module_chars.values()))) * 100
            print(f"  - {mod:20s}: ~{chars // 4:>7,} tokens ({pct:4.1f}%)")

    if file_stats:
        print("\nTop 5 Largest Files in Context:")
        for path, chars, lines, mode in sorted(file_stats, key=lambda x: x[1], reverse=True)[:5]:
            m_flag = f" [{mode}]" if mode != 'full' else ""
            print(f"  - {path}: ~{chars // 4:,} tokens ({lines} lines){m_flag}")

    if args.clipboard:
        with open(output_file, 'r', encoding='utf-8') as f:
            full_text = f.read()
        if copy_to_clipboard(full_text):
            print("\n[Clipboard]: Context copied to clipboard!")
        else:
            print("\n[Clipboard]: Could not copy to clipboard.")

    print("=" * 55)


if __name__ == "__main__":
    main()