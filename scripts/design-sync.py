#!/usr/bin/env python3
"""design-sync — apply a Claude Design delta package to a git repo and commit it.

Generic: drop this file into any repo's scripts/ folder together with a `.design-sync.json`
at the repo root. Nothing in here is specific to one project.

Package format (a zip that mirrors the repo, added/changed files only):

    <repo paths…>                    copied into the repo
    .design-delta/manifest.json      never copied; see MANIFEST FIELDS below
    .design-delta/COMMIT_MSG         commit message, used as-is (git commit -F)
    .design-delta/PR_BODY.md         optional PR description (--pr)

MANIFEST FIELDS
    format   1
    project  must equal `project` in .design-sync.json (stops packages for other repos)
    id       unique package id, e.g. "ue-v2-1216"
    branch   branch to commit on, created from <remote>/<baseBranch>
    base     commit the package was built on; files changed upstream since then are not overwritten
    files    {"path": "sha256", …}  every file is verified before anything is copied
    delete   ["path", …]            optional

.design-sync.json (repo root, trusted; post-step commands live here, never in packages)
    {
      "project": "my-app",
      "baseBranch": "main",
      "remote": "origin",
      "downloads": "~/Downloads",
      "identity": {"allowSuffixes": ["@users.noreply.github.com"],   # optional identity guard
                   "allowHistoryAuthors": true},
      "steps": {                                               # run when a package touches `when`
        "web-build": {"run": "npm ci && npm run build", "cwd": "web", "when": ["web/"],
                      "required": true, "cleanup": ["web/package-lock.json"]}
      }
    }

USAGE (from anywhere inside the repo)
    python3 scripts/design-sync.py              newest unapplied package in Downloads → commit
    python3 scripts/design-sync.py PACKAGE.zip  a specific package
    python3 scripts/design-sync.py --watch      keep running; apply each new package as it lands
    python3 scripts/design-sync.py --pr         also push the branch and open a PR with gh
    python3 scripts/design-sync.py --current-branch  apply onto the current branch (for worktrees)
    python3 scripts/design-sync.py --no-commit  copy files only
    python3 scripts/design-sync.py --list       show packages found and whether they are applied

Applied package ids are kept in .git/design-sync-applied (never committed).
"""
from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile
from pathlib import Path, PurePosixPath

META = '.design-delta'
MANIFEST = f'{META}/manifest.json'
CONFIG = '.design-sync.json'


def say(msg: str) -> None:
    print(msg, flush=True)


def repo_root() -> Path:
    try:
        top = subprocess.run(['git', 'rev-parse', '--show-toplevel'], check=True, text=True,
                             stdout=subprocess.PIPE, stderr=subprocess.DEVNULL).stdout.strip()
        return Path(top)
    except subprocess.CalledProcessError:
        raise SystemExit('✗ Run this inside a git repository')


ROOT = repo_root()


def git(*args: str, check: bool = True, capture: bool = False) -> str:
    res = subprocess.run(['git', *args], cwd=ROOT, check=check, text=True,
                         stdout=subprocess.PIPE if capture else None,
                         stderr=subprocess.STDOUT if capture else None)
    return (res.stdout or '').strip() if capture else ''


# ----------------------------------------------------------------------------------- packages

def read_manifest(zpath: Path) -> dict | None:
    """Manifest of a package, or of the first package inside a 'Download all' bundle."""
    try:
        with zipfile.ZipFile(zpath) as z:
            names = z.namelist()
            if MANIFEST in names:
                return json.loads(z.read(MANIFEST))
            for n in names:
                if n.lower().endswith('.zip'):
                    with zipfile.ZipFile(z.open(n)) as inner:  # type: ignore[arg-type]
                        if MANIFEST in inner.namelist():
                            return json.loads(inner.read(MANIFEST))
    except (zipfile.BadZipFile, OSError, KeyError, ValueError):
        return None
    return None


def extract(zpath: Path, dest: Path) -> Path:
    with zipfile.ZipFile(zpath) as z:
        if MANIFEST in z.namelist():
            z.extractall(dest)
            return dest
        for n in z.namelist():
            if n.lower().endswith('.zip'):
                inner = dest / '_inner.zip'
                inner.write_bytes(z.read(n))
                with zipfile.ZipFile(inner) as iz:
                    if MANIFEST in iz.namelist():
                        iz.extractall(dest / 'pkg')
                        return dest / 'pkg'
    raise SystemExit(f'✗ {zpath.name} is not a design delta package')


def safe_rel(path: str) -> bool:
    p = PurePosixPath(path)
    return not p.is_absolute() and '..' not in p.parts and p.parts[:1] not in (('.git',), (META,))


def sha256(p: Path) -> str:
    h = hashlib.sha256()
    with p.open('rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


# ------------------------------------------------------------------------------------- config

def load_config(pkg_root: Path | None, allow_bootstrap: bool) -> dict:
    cfg_path = ROOT / CONFIG
    if cfg_path.exists():
        return json.loads(cfg_path.read_text())
    if allow_bootstrap and pkg_root is not None and (pkg_root / CONFIG).exists():
        cfg = json.loads((pkg_root / CONFIG).read_text())
        say(f'→ First run: using {CONFIG} from the package (it is part of this commit)')
        for name, step in cfg.get('steps', {}).items():
            say(f'   step {name}: {step["run"]}')
        return cfg
    raise SystemExit(f'✗ No {CONFIG} at the repo root')


def downloads_dir(cfg: dict | None) -> Path:
    return Path((cfg or {}).get('downloads', '~/Downloads')).expanduser()


def applied_log() -> Path:
    return Path(git('rev-parse', '--git-common-dir', capture=True)).resolve() / 'design-sync-applied'


def applied_ids() -> set[str]:
    log = applied_log()
    return set(log.read_text().split()) if log.exists() else set()


def find_packages(folder: Path, project: str | None) -> list[tuple[Path, dict]]:
    out = []
    for z in sorted(folder.glob('*.zip'), key=lambda p: p.stat().st_mtime, reverse=True):
        m = read_manifest(z)
        if m and (project is None or m.get('project') == project):
            out.append((z, m))
    return out


def identity_allowed(cfg: dict, email: str, base_ref: str) -> bool:
    """`identity` in the config: allowSuffixes (e.g. GitHub noreply) and/or allowHistoryAuthors
    (an address that already authored commits on the base branch). No `identity` = no check."""
    rule = cfg.get('identity')
    if not rule:
        return True
    if not email:
        return False
    if any(email.endswith(s) for s in rule.get('allowSuffixes', [])):
        return True
    if rule.get('allowHistoryAuthors'):
        authors = set(git('log', '-1000', '--format=%ae', base_ref, check=False, capture=True).split())
        return email in authors
    return False


# -------------------------------------------------------------------------------------- apply

def apply(zpath: Path, manifest: dict, args: argparse.Namespace) -> bool:
    pid = manifest['id']
    say(f'→ Package {pid} — {manifest.get("title", "")}  [{zpath.name}]')
    with tempfile.TemporaryDirectory(prefix='design-sync-') as tmp:
        root = extract(zpath, Path(tmp))
        cfg = load_config(root, allow_bootstrap=not args.watch)
        if manifest.get('project') != cfg.get('project'):
            say(f'✗ Package is for "{manifest.get("project")}", this repo is "{cfg.get("project")}"')
            return False
        remote, base_branch = cfg.get('remote', 'origin'), cfg.get('baseBranch', 'main')
        branch, base = manifest.get('branch', f'design/{pid}'), manifest.get('base')
        files: dict[str, str] = manifest['files']
        deletes: list[str] = manifest.get('delete', [])

        # 1. integrity + path safety
        unsafe = [f for f in [*files, *deletes] if not safe_rel(f)]
        if unsafe:
            say(f'✗ Unsafe path in package: {unsafe[0]}')
            return False
        bad = [f for f, h in files.items() if not (root / f).is_file() or sha256(root / f) != h]
        if bad:
            say(f'✗ {len(bad)} file(s) do not match the manifest (e.g. {bad[0]}) — re-download the package')
            return False

        # 2. keep local work safe; branch from <remote>/<baseBranch> unless --current-branch
        if args.current_branch:
            branch = git('rev-parse', '--abbrev-ref', 'HEAD', capture=True)
            say(f'→ Applying on current branch {branch}')
        else:
            if git('status', '--porcelain', capture=True):
                git('stash', 'push', '-u', '-q', '-m', f'before-{pid}')
                say(f'→ Uncommitted work stashed as "before-{pid}" (git stash list / git stash pop)')
            git('fetch', '-q', remote)
            say(f'→ Switching to {branch} (repo git hooks such as post-checkout may run now and take a while)')
            has_branch = subprocess.run(['git', 'show-ref', '--verify', '--quiet', f'refs/heads/{branch}'], cwd=ROOT).returncode == 0
            if has_branch:
                git('switch', '-q', branch)
            else:
                git('switch', '-q', '-c', branch, f'{remote}/{base_branch}')

        # 3. never silently overwrite upstream edits made after the package's base
        if base and not args.force:
            if subprocess.run(['git', 'cat-file', '-e', f'{base}^{{commit}}'], cwd=ROOT, stderr=subprocess.DEVNULL).returncode != 0:
                say(f'! Base {base[:8]} is not in this clone; skipping the upstream-change check')
            else:
                changed = git('diff', '--name-only', base, f'{remote}/{base_branch}', '--', *files, *deletes, capture=True)
                if changed:
                    say(f'✗ Changed on {remote}/{base_branch} after the package was built (ask for a rebuilt package, or --force):')
                    say('  ' + '\n  '.join(changed.splitlines()[:20]))
                    return False

        # 4. copy + delete
        for f in files:
            dst = ROOT / f
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(root / f, dst)
        for f in deletes:
            if (ROOT / f).exists():
                git('rm', '-q', '-r', '--', f)
        say(f'→ Copied {len(files)} file(s), deleted {len(deletes)}')

        # 5. post steps from the trusted repo config, only for areas the package touches
        touched = list(files) + deletes
        for name, step in cfg.get('steps', {}).items():
            when = step.get('when', [])
            if when and not any(f.startswith(tuple(when)) for f in touched):
                continue
            if step.get('requires') and not shutil.which(step['requires']):
                say(f'! Step {name} skipped ({step["requires"]} not installed)')
                continue
            ok = subprocess.run(step['run'], shell=True, cwd=ROOT / step.get('cwd', '.'),
                                stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT).returncode == 0
            for c in step.get('cleanup', []):
                (ROOT / c).unlink(missing_ok=True)
            if ok:
                say(f'→ Step {name}: ok')
            elif step.get('required'):
                say(f'✗ Step {name} failed — run it by hand to see why: (cd {step.get("cwd", ".")} && {step["run"]}). Nothing committed.')
                return False
            else:
                say(f'! Step {name} failed (optional); continuing')

        # 6. commit
        if args.no_commit:
            say('✓ Synced (not committed)')
        else:
            email = git('config', 'user.email', check=False, capture=True)
            if not identity_allowed(cfg, email, f'{remote}/{base_branch}'):
                say(f'✗ git user.email "{email or "(unset)"}" is not an allowed identity for this repo. Files are synced, not committed.')
                say('  Use your personal address (one already on the main history, or a GitHub noreply address):')
                say('  git config --local user.email "<you>@users.noreply.github.com", then re-run this script.')
                return False
            git('add', '-A')
            if not git('status', '--porcelain', capture=True):
                say('✓ Nothing to commit — the package is already on this branch')
            else:
                git('commit', '-q', '-F', str(root / META / 'COMMIT_MSG'))
                say(f'✓ Committed on {branch}: {git("log", "-1", "--format=%h %s", capture=True)}')

        # 7. optional push + PR
        if args.pr and not args.no_commit:
            git('push', '-q', '-u', remote, branch)
            title = (root / META / 'COMMIT_MSG').read_text().splitlines()[0]
            body = root / META / 'PR_BODY.md'
            if shutil.which('gh'):
                cmd = ['gh', 'pr', 'create', '--base', base_branch, '--head', branch, '--title', title,
                       '--body-file' if body.exists() else '--body', str(body) if body.exists() else '']
                say(subprocess.run(cmd, cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT).stdout.strip())
            else:
                say(f'! gh not installed — {branch} is pushed; open the PR on the web')

    with applied_log().open('a') as f:
        f.write(pid + '\n')
    return True


def main() -> int:
    ap = argparse.ArgumentParser(description='Apply a Claude Design delta package and commit it.')
    ap.add_argument('package', nargs='?', help='package zip (default: newest unapplied one in Downloads)')
    ap.add_argument('--watch', action='store_true', help='keep running; apply each new package as it lands')
    ap.add_argument('--pr', action='store_true', help='push the branch and open a PR (gh) after committing')
    ap.add_argument('--current-branch', action='store_true', help='apply onto the current branch without fetching or switching (for worktrees)')
    ap.add_argument('--no-commit', action='store_true', help='copy files only')
    ap.add_argument('--force', action='store_true', help='overwrite files changed upstream since the package base')
    ap.add_argument('--list', action='store_true', help='list packages found in Downloads')
    args = ap.parse_args()

    cfg_path = ROOT / CONFIG
    cfg = json.loads(cfg_path.read_text()) if cfg_path.exists() else None
    project = cfg.get('project') if cfg else None
    folder = downloads_dir(cfg)

    if args.package:
        z = Path(args.package).expanduser()
        m = read_manifest(z)
        if not m:
            say(f'✗ {z} is not a design delta package (no {MANIFEST})')
            return 1
        return 0 if apply(z, m, args) else 1

    if args.list:
        done = applied_ids()
        for z, m in find_packages(folder, project):
            say(f'{"applied " if m["id"] in done else "new     "} {m["id"]:<20} {z.name}')
        return 0

    if args.watch:
        if cfg is None:
            say(f'✗ --watch needs {CONFIG} in the repo; run once without --watch first')
            return 1
        say(f'Watching {folder} for "{project}" design packages — Ctrl-C to stop')
        while True:
            done = applied_ids()
            for z, m in find_packages(folder, project):
                if m['id'] not in done:
                    if not apply(z, m, args):
                        with applied_log().open('a') as f:   # do not retry a failing package forever
                            f.write(m['id'] + '\n')
                        say(f'  (skipped from now on; fix it, then run: python3 scripts/design-sync.py "{z}")')
                    break
            time.sleep(5)

    done = applied_ids()
    for z, m in find_packages(folder, project):
        if m['id'] not in done:
            return 0 if apply(z, m, args) else 1
    say(f'✓ No new design package in {folder}')
    return 0


if __name__ == '__main__':
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        sys.exit(130)
