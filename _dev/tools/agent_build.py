#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Coalescing build queue for parallel AI agents on this machine.

All agent sessions and all worktrees of this project share one queue
(state in %TEMP%/project-y-build-queue, override with
RAIDPACK_BUILD_QUEUE_DIR). At most one build runs at a time. A request
created BEFORE the next build starts is covered by that build and does
not trigger a duplicate build afterwards; the waiting agent receives
the covering build's exit code and log tail.

Usage:
  py -3 agent_build.py --mod                 full build + deploy (_dev/build-mod.bat)
  py -3 agent_build.py --gradle clean build  only Gradle tasks (_dev/gradlew.bat ...)
  py -3 agent_build.py --cmd "some command"  arbitrary command via cmd.exe /c
  py -3 agent_build.py --list                show queue state

Options (before --gradle argument list if used):
  --wait SECONDS   max seconds to wait for a slot / coverage (default 1800,
                   or env RAIDPACK_BUILD_WAIT)
  --tail N         log lines printed at the end (default 40)
  --json           also print the result as one JSON line
  --quiet          suppress periodic waiting reports
  --no-foreign-check  skip detection of builds started outside the queue

Builds (--mod / --gradle) are not started while the Minecraft client is
running: the queue waits for the game to close within --wait and exits 3
if the wait times out.

Exit codes: 0 success (own build or covered by another build),
non-zero = the build's own exit code when it failed,
3 = waiting in the queue timed out (re-run the same request).
"""
import json
import os
import random
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
from contextlib import contextmanager

VERSION = 1
POLL_SEC = 0.4
GHOST_SEC = 45          # queued ticket without a live client poll this long is abandoned
LOCK_TIMEOUT_SEC = 60   # max wait for the short state lock
SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
DEV_DIR = os.path.dirname(SCRIPT_DIR)
ROOT = os.path.dirname(DEV_DIR)
BUILD_MOD_BAT = os.path.realpath(os.environ.get('RAIDPACK_BUILD_MOD') or os.path.join(DEV_DIR, 'build-mod.bat'))
GRADLEW_BAT = os.path.realpath(os.environ.get('RAIDPACK_GRADLEW') or os.path.join(DEV_DIR, 'gradlew.bat'))
GAME_CHECK_SCRIPT = os.path.join(SCRIPT_DIR, 'assert-game-closed.ps1')
PS_SCRIPT = ("$p=Get-CimInstance Win32_Process; foreach($x in $p){ "
             "Write-Output ('{0}|{1}|{2}' -f $x.ProcessId,$x.ParentProcessId,"
             "($x.CommandLine -replace '[\\r\\n|]',' ')) }")
BUILD_RE = re.compile(r'(gradlew|build-mod|GradleMain|GradleWrapperMain|gradle-wrapper)', re.I)


def now():
    return time.time()


def say(msg):
    try:
        print(msg, flush=True)
    except UnicodeEncodeError:
        sys.stdout.buffer.write((str(msg) + '\n').encode('utf-8', 'replace'))
        sys.stdout.buffer.flush()


def ago(sec):
    sec = max(0, int(sec))
    if sec < 60:
        return '%ds' % sec
    m, s = divmod(sec, 60)
    if m < 60:
        return '%dm%02ds' % (m, s)
    h, m = divmod(m, 60)
    return '%dh%02dm' % (h, m)


def queue_dir():
    d = os.environ.get('RAIDPACK_BUILD_QUEUE_DIR')
    if not d:
        d = os.path.join(tempfile.gettempdir(), 'project-y-build-queue')
    for sub in ('', 'logs', 'running'):
        os.makedirs(os.path.join(d, sub), exist_ok=True)
    return d


def stale_sec():
    try:
        return float(os.environ.get('RAIDPACK_BUILD_STALE_SEC', '30'))
    except ValueError:
        return 30.0


# ---------------------------------------------------------------- locking

def _lock_stale(lockdir):
    try:
        age = now() - os.path.getmtime(lockdir)
    except OSError:
        return False
    return age > max(stale_sec(), 30.0)


def _break_lock(lockdir):
    trash = lockdir + '.dead-%d-%d' % (os.getpid(), random.randint(0, 1 << 30))
    try:
        os.rename(lockdir, trash)
    except OSError:
        return
    shutil.rmtree(trash, ignore_errors=True)


def _release_lock(lockdir):
    try:
        with open(os.path.join(lockdir, 'pid')) as f:
            pid = f.read().strip()
    except OSError:
        return
    if pid != str(os.getpid()):
        return
    trash = lockdir + '.rel-%d-%d' % (os.getpid(), random.randint(0, 1 << 30))
    try:
        os.rename(lockdir, trash)
    except OSError:
        shutil.rmtree(lockdir, ignore_errors=True)
        return
    shutil.rmtree(trash, ignore_errors=True)


@contextmanager
def dir_lock(lockdir):
    deadline = now() + LOCK_TIMEOUT_SEC
    while True:
        try:
            os.mkdir(lockdir)
            break
        except FileExistsError:
            if _lock_stale(lockdir):
                _break_lock(lockdir)
                continue
            if now() > deadline:
                raise TimeoutError('timed out waiting for lock ' + lockdir)
            time.sleep(0.03 + random.random() * 0.05)
    try:
        with open(os.path.join(lockdir, 'pid'), 'w') as f:
            f.write(str(os.getpid()))
    except OSError:
        pass
    try:
        yield
    finally:
        _release_lock(lockdir)


# ------------------------------------------------------------------- state

def state_path(qd):
    return os.path.join(qd, 'state.json')


def load_state(qd):
    try:
        with open(state_path(qd), 'r', encoding='utf-8') as f:
            data = json.load(f)
        if isinstance(data, dict) and 'tickets' in data:
            data.setdefault('seq_next', 1)
            data.setdefault('running', None)
            data.setdefault('last_build', None)
            return data
    except (OSError, ValueError):
        pass
    return {'version': VERSION, 'seq_next': 1, 'tickets': {}, 'running': None, 'last_build': None}


def save_state(qd, st):
    tmp = os.path.join(qd, 'state.json.tmp.%d' % os.getpid())
    with open(tmp, 'w', encoding='utf-8') as f:
        json.dump(st, f, ensure_ascii=False, indent=1, sort_keys=True)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, state_path(qd))


@contextmanager
def locked_state(qd):
    with dir_lock(os.path.join(qd, 'state.lock')):
        st = load_state(qd)
        try:
            yield st
        finally:
            save_state(qd, st)


def prune(st):
    t = now()
    st['tickets'] = {
        tid: tk for tid, tk in st['tickets'].items()
        if not (tk['status'] in ('done', 'failed', 'covered', 'abandoned')
                and tk.get('finished') and t - tk['finished'] > 3600)
    }
    finished = sorted(
        (tk for tk in st['tickets'].values() if tk['status'] not in ('queued', 'running')),
        key=lambda tk: tk.get('finished') or 0)
    while len(st['tickets']) > 250 and finished:
        old = finished.pop(0)
        st['tickets'].pop(old['id'], None)


def reap_ghosts(st):
    t = now()
    for tk in st['tickets'].values():
        if tk['pid'] == os.getpid():
            continue
        if tk['status'] == 'queued' and t - tk.get('seen_at', tk['created']) > GHOST_SEC:
            tk['status'] = 'abandoned'
            tk['finished'] = t
            tk['note'] = 'client vanished while queued'


def running_is_stale(qd, st):
    r = st.get('running')
    if not r:
        return False
    hb = os.path.join(qd, 'running', r.get('hb', ''))
    try:
        age = now() - os.path.getmtime(hb)
    except OSError:
        age = now() - r.get('claimed_at', now())
    return age > stale_sec()


def next_queued(st):
    best = None
    for tk in st['tickets'].values():
        if tk['status'] != 'queued':
            continue
        if best is None or tk['seq'] < best['seq']:
            best = tk
    return best['id'] if best else None


def grantor_covers(g, tk):
    if not g or tk['id'] == g.get('ticket'):
        return False
    if g.get('started', 0) < tk['created']:
        return False
    if tk['kind'] == 'mod':
        return g.get('kind') == 'mod'
    if tk['kind'] == 'gradle':
        return g.get('kind') == 'mod' or (
            g.get('kind') == 'gradle'
            and list(g.get('args') or []) == list(tk.get('args') or []))
    if tk['kind'] == 'cmd':
        return g.get('kind') == 'cmd' and g.get('cmd') == tk.get('cmd')
    return False


# ------------------------------------------------------- foreign build scan

def foreign_builds(st_snapshot):
    roots = {os.getpid()}
    for tk in st_snapshot['tickets'].values():
        if tk['status'] in ('queued', 'running'):
            roots.add(tk['pid'])
    try:
        out = subprocess.run(
            ['powershell', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-Command', PS_SCRIPT],
            capture_output=True, text=True, encoding='utf-8', errors='replace',
            timeout=15, stdin=subprocess.DEVNULL)
        lines = out.stdout.splitlines()
    except Exception:
        return []
    procs = {}
    children = {}
    for ln in lines:
        parts = ln.split('|', 2)
        if len(parts) < 3:
            continue
        try:
            pid = int(parts[0])
            ppid = int(parts[1])
        except ValueError:
            continue
        procs[pid] = (ppid, parts[2])
        children.setdefault(ppid, []).append(pid)
    mine = set(roots)
    stack = list(roots)
    while stack:
        cur = stack.pop()
        for ch in children.get(cur, ()):
            if ch not in mine:
                mine.add(ch)
                stack.append(ch)
    root_low = ROOT.lower()
    res = []
    for pid, (ppid, cmd) in procs.items():
        if pid in mine or not BUILD_RE.search(cmd):
            continue
        if 'GradleDaemon' in cmd and 'GradleMain' not in cmd:
            continue
        cl = cmd.lower()
        if root_low in cl or '\\_dev\\gradlew' in cl or '\\_dev\\build-mod' in cl:
            res.append((pid, cmd[:160]))
    return res


def foreign_now(qd):
    return foreign_builds(load_state(qd))


# --------------------------------------------------------------- game guard

def game_state():
    """Return ('closed' | 'running' | 'unknown', note).

    Uses assert-game-closed.ps1: exit 0 = game closed, 1 = game running,
    anything else = the state could not be verified (fail closed).
    """
    script = os.path.realpath(os.environ.get('RAIDPACK_GAME_CHECK_SCRIPT') or GAME_CHECK_SCRIPT)
    try:
        out = subprocess.run(
            ['powershell', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', script],
            capture_output=True, text=True, encoding='utf-8', errors='replace',
            timeout=20, stdin=subprocess.DEVNULL)
    except Exception as ex:
        return ('unknown', 'game check failed: %r' % (ex,))
    if out.returncode == 0:
        return ('closed', None)
    if out.returncode == 1:
        return ('running', 'game is running')
    return ('unknown', 'game check exit %s' % out.returncode)


def kill_tree(pid):
    if not pid:
        return
    try:
        subprocess.run(['taskkill', '/PID', str(pid), '/T', '/F'],
                       capture_output=True, timeout=20, stdin=subprocess.DEVNULL)
    except Exception:
        pass


class Heartbeat:
    def __init__(self, path):
        self.path = path
        self.evt = threading.Event()
        self.thread = None

    def _touch(self):
        try:
            with open(self.path, 'a'):
                pass
            os.utime(self.path, None)
        except OSError:
            pass

    def _run(self):
        while not self.evt.is_set():
            self._touch()
            self.evt.wait(1.0)

    def start(self):
        self._touch()
        self.thread = threading.Thread(target=self._run, daemon=True)
        self.thread.start()

    def stop(self):
        self.evt.set()


# ------------------------------------------------------------------ build

def build_env(ticket):
    env = dict(os.environ)
    env['RAIDPACK_BUILD_TICKET'] = ticket['id']
    env['RAIDPACK_AGENT_BUILD'] = '1'
    if not env.get('JAVA_HOME'):
        cand = os.path.join(env.get('ProgramFiles', r'C:\Program Files'), 'Java', 'jdk-17')
        if os.path.exists(os.path.join(cand, 'bin', 'java.exe')):
            env['JAVA_HOME'] = cand
            env['PATH'] = os.path.join(cand, 'bin') + os.pathsep + env.get('PATH', '')
    return env


def _q(s):
    # cmd.exe quoting helper: quote only when the string has spaces.
    if ' ' in s and not (s.startswith('"') and s.endswith('"')):
        return '"' + s + '"'
    return s


def command_for(ticket):
    # Verbatim string launch via cmd.exe /d /c <line>. A list form would
    # make Python backslash-escape the quotes cmd.exe needs, so the line
    # is built as plain text end to end.
    if ticket['kind'] == 'mod':
        line = 'call ' + _q(BUILD_MOD_BAT)
        cwd = DEV_DIR
    elif ticket['kind'] == 'gradle':
        args = list(ticket.get('args') or ['build'])
        line = 'call ' + _q(GRADLEW_BAT) + ' ' + ' '.join(args)
        cwd = DEV_DIR
    else:
        line = ticket.get('cmd', '')
        cwd = ticket.get('cwd') or DEV_DIR
        if not os.path.isdir(cwd):
            cwd = DEV_DIR
    return 'cmd.exe /d /c ' + line, cwd


def print_tail(logpath, n):
    if not logpath or n <= 0:
        return
    try:
        with open(logpath, 'r', encoding='utf-8', errors='replace') as f:
            lines = f.read().splitlines()
    except OSError:
        return
    say('----- log tail (%s, last %d of %d lines) -----' % (logpath, min(n, len(lines)), len(lines)))
    for ln in lines[-n:]:
        say(ln)
    say('----- end of log tail -----')


def execute_ticket(qd, ticket):
    tid = ticket['id']
    cmd, cwd = command_for(ticket)
    logpath = os.path.join(qd, 'logs', tid + '.log')
    started = now()
    with locked_state(qd) as st:
        tk = st['tickets'].get(tid)
        if tk:
            tk['started'] = started
            tk['log'] = logpath
            tk['status'] = 'running'
    say('[agent-build] ticket %s building: %s' % (tid, ticket['label']))
    say('[agent-build] log: %s' % logpath)
    hbpath = os.path.join(qd, 'running', tid + '.hb')
    hb = Heartbeat(hbpath)
    hb.start()
    proc = None
    launched = False
    rc = 1
    try:
        with open(logpath, 'wb') as lf:
            proc = subprocess.Popen(cmd, cwd=cwd, stdout=lf, stderr=subprocess.STDOUT,
                                    stdin=subprocess.DEVNULL, env=build_env(ticket))
            launched = True
            with locked_state(qd) as st:
                tk = st['tickets'].get(tid)
                if tk:
                    tk['child_pid'] = proc.pid
            rc = proc.wait()
    except KeyboardInterrupt:
        rc = 130
        if proc is not None:
            kill_tree(proc.pid)
    except Exception as ex:
        rc = 1
        say('[agent-build] failed to launch command: %r' % (ex,))
    finally:
        hb.stop()
    finished = now()
    with locked_state(qd) as st:
        tk = st['tickets'].get(tid)
        if tk:
            tk['status'] = 'done' if rc == 0 else 'failed'
            tk['exit_code'] = rc
            tk['finished'] = finished
            tk['seen_at'] = finished
            if not launched:
                tk['note'] = 'command could not be launched'
        r = st.get('running')
        if r and r.get('ticket') == tid:
            st['running'] = None
        if launched:
            st['last_build'] = {
                'ticket': tid, 'kind': ticket['kind'], 'args': ticket.get('args'),
                'cmd': ticket.get('cmd'), 'label': ticket['label'],
                'started': started, 'finished': finished, 'exit_code': rc, 'log': logpath,
            }
    try:
        os.unlink(hbpath)
    except OSError:
        pass
    return rc, logpath


# ------------------------------------------------------------- queue client

def report_waiting(qd, tid, info):
    st = load_state(qd)
    me = st['tickets'].get(tid, {})
    running = info.get('running_ticket')
    rlabel = '-'
    if running:
        rtk = st['tickets'].get(running, {})
        since = (st.get('running') or {}).get('claimed_at', now())
        rlabel = '%s (%s, claimed %s ago)' % (running, (rtk.get('label', '?')[:60]), ago(now() - since))
    extra = ''
    if info.get('holding'):
        extra += '; holding for external build'
    if info.get('game') == 'running':
        extra += '; game is running (builds are forbidden, waiting for the game to close)'
    elif info.get('game') == 'unknown':
        extra += '; cannot verify that the game is closed, waiting'
    say('[agent-build] waiting: ticket %s (%s); running: %s; queued: %d%s' % (
        tid, (me.get('label', '?')[:60]), rlabel, info.get('queued', 0), extra))


def wait_or_run(qd, tid, wait_sec, do_foreign, quiet):
    deadline = now() + wait_sec
    hold_until = 0.0
    last_report = 0.0
    last_game_report = 0.0
    game_block = None
    while True:
        action = None
        info = {}
        kind = None
        holding = now() < hold_until
        with locked_state(qd) as st:
            reap_ghosts(st)
            prune(st)
            me = st['tickets'].get(tid)
            if me is None:
                return ('abandoned', None)
            kind = me.get('kind')
            me['seen_at'] = now()
            if me['status'] == 'abandoned':
                return ('abandoned', None)
            if st.get('running') and running_is_stale(qd, st):
                old = st['tickets'].get(st['running']['ticket'], {})
                if old.get('status') == 'running':
                    old['status'] = 'failed'
                    old['finished'] = now()
                    old['exit_code'] = 1
                    old['note'] = 'owner vanished (stale heartbeat); slot broken by ' + tid
                    info['kill_pid'] = old.get('child_pid')
                st['running'] = None
            g = st.get('last_build')
            if me['status'] == 'queued' and g and grantor_covers(g, me):
                me['status'] = 'covered'
                me['covered_by'] = g['ticket']
                me['finished'] = now()
                me['exit_code'] = g['exit_code']
                action = 'covered'
                info['grantor'] = dict(g)
            elif not holding and not st.get('running') and me['status'] == 'queued':
                if next_queued(st) == tid:
                    action = 'preflight'
            if st.get('running'):
                info['running_ticket'] = st['running']['ticket']
            info['queued'] = sum(1 for t in st['tickets'].values() if t['status'] == 'queued')
            info['holding'] = holding
        if info.get('kill_pid'):
            kill_tree(info['kill_pid'])
        if action == 'covered':
            return ('covered', info['grantor'])
        if action == 'preflight':
            foreign = foreign_now(qd) if do_foreign else []
            if foreign:
                hold_until = now() + 5
                say('[agent-build] external build(s) detected (pids %s); slot released, waiting'
                    % ([p for p, _ in foreign],))
            else:
                gs, gnote = game_state() if kind in ('mod', 'gradle') else ('closed', None)
                if gs == 'closed':
                    game_block = None
                    covered_grantor = None
                    claimed = False
                    with locked_state(qd) as st:
                        me = st['tickets'].get(tid)
                        if me is None:
                            return ('abandoned', None)
                        if me['status'] == 'abandoned':
                            return ('abandoned', None)
                        g = st.get('last_build')
                        if me['status'] == 'queued' and g and grantor_covers(g, me):
                            me['status'] = 'covered'
                            me['covered_by'] = g['ticket']
                            me['finished'] = now()
                            me['exit_code'] = g['exit_code']
                            covered_grantor = dict(g)
                        elif not st.get('running') and me['status'] == 'queued' and next_queued(st) == tid:
                            st['running'] = {'ticket': tid, 'pid': os.getpid(),
                                             'claimed_at': now(), 'hb': tid + '.hb'}
                            me['status'] = 'running'
                            claimed = True
                    if covered_grantor is not None:
                        return ('covered', covered_grantor)
                    if claimed:
                        return ('run', None)
                else:
                    hold_until = now() + 2.5
                    if not quiet and (game_block != gs or now() - last_game_report >= 15):
                        if gs == 'running':
                            say('[agent-build] build is forbidden while the game is running; waiting for the game to close')
                        else:
                            say('[agent-build] cannot verify that the game is closed (%s); waiting' % gnote)
                        last_game_report = now()
                        last_report = now()
                    game_block = gs
        info['game'] = game_block if game_block and now() < hold_until else None
        if now() > deadline:
            with locked_state(qd) as st:
                tk = st['tickets'].get(tid)
                if tk and tk['status'] == 'queued':
                    tk['status'] = 'abandoned'
                    tk['finished'] = now()
                    note = 'wait timeout'
                    if game_block == 'running':
                        note = 'wait timeout: game is running'
                    elif game_block == 'unknown':
                        note = 'wait timeout: game state unknown'
                    tk['note'] = note
                if st.get('running') and st['running']['ticket'] == tid:
                    st['running'] = None
            return ('abandoned', {'reason': game_block})
        if not quiet and now() - last_report >= 15:
            last_report = now()
            report_waiting(qd, tid, info)
        time.sleep(POLL_SEC)


def print_result(result, as_json):
    parts = ['RESULT', 'ticket=%s' % result['ticket'], 'status=%s' % result['status']]
    if result.get('covered_by'):
        parts.append('covered_by=%s' % result['covered_by'])
    parts.append('exit_code=%s' % result.get('exit_code'))
    if result.get('log'):
        parts.append('log=%s' % result['log'])
    say(' '.join(parts))
    if as_json:
        say(json.dumps(result))


def do_list(qd):
    gs, gnote = game_state()
    if gs == 'running':
        say('game: running (builds are forbidden)')
    elif gs == 'closed':
        say('game: closed')
    else:
        say('game: unknown (%s)' % gnote)
    with locked_state(qd) as st:
        say('queue dir: %s' % qd)
        r = st.get('running')
        if r:
            tk = st['tickets'].get(r['ticket'], {})
            say('running: %s (%s) claimed %s ago'
                % (r['ticket'], tk.get('label', '?'), ago(now() - r.get('claimed_at', now()))))
        else:
            say('running: -')
        g = st.get('last_build')
        if g:
            say('last_build: ticket=%s kind=%s exit=%s started=%s finished=%s'
                % (g['ticket'], g.get('kind'), g.get('exit_code'),
                   time.strftime('%H:%M:%S', time.localtime(g.get('started', 0))),
                   time.strftime('%H:%M:%S', time.localtime(g.get('finished', 0)))))
            say('  label: %s' % g.get('label'))
            say('  log: %s' % g.get('log'))
        else:
            say('last_build: -')
        qs = sorted((t for t in st['tickets'].values() if t['status'] == 'queued'),
                    key=lambda t: t['seq'])
        say('queued (%d):' % len(qs))
        for t in qs:
            say('  %s (%s) waiting %s' % (t['id'], (t.get('label', '?')[:80]), ago(now() - t['created'])))
    return 0


# -------------------------------------------------------------------- CLI

def print_help():
    say(__doc__)


def parse(argv):
    o = {'mod': False, 'gradle': None, 'cmd': None, 'wait': None, 'tail': 40,
         'list': False, 'json': False, 'no_foreign': False, 'quiet': False}
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == '--mod':
            o['mod'] = True
        elif a == '--list':
            o['list'] = True
        elif a == '--json':
            o['json'] = True
        elif a == '--quiet':
            o['quiet'] = True
        elif a == '--no-foreign-check':
            o['no_foreign'] = True
        elif a == '--wait':
            i += 1
            o['wait'] = float(argv[i])
        elif a == '--tail':
            i += 1
            o['tail'] = int(argv[i])
        elif a == '--cmd':
            i += 1
            o['cmd'] = argv[i]
        elif a == '--gradle':
            # Gradle args run to the end, but queue options (--wait/--tail/
            # --json/--quiet/--no-foreign-check) are still recognised among
            # them; put a bare '--' to stop recognising queue options.
            rest = argv[i + 1:]
            gradle_args = []
            j = 0
            literal = False
            while j < len(rest):
                t = rest[j]
                if literal:
                    gradle_args.append(t)
                elif t == '--':
                    literal = True
                elif t == '--json':
                    o['json'] = True
                elif t == '--quiet':
                    o['quiet'] = True
                elif t == '--list':
                    o['list'] = True
                elif t == '--no-foreign-check':
                    o['no_foreign'] = True
                elif t == '--wait':
                    j += 1
                    o['wait'] = float(rest[j])
                elif t == '--tail':
                    j += 1
                    o['tail'] = int(rest[j])
                elif t in ('-h', '--help'):
                    print_help()
                    raise SystemExit(0)
                else:
                    gradle_args.append(t)
                j += 1
            o['gradle'] = gradle_args or ['build']
            break
        elif a in ('-h', '--help'):
            print_help()
            raise SystemExit(0)
        else:
            say('agent-build: unknown argument %r (see --help)' % a)
            raise SystemExit(2)
        i += 1
    kinds = sum(1 for v in (o['mod'], o['gradle'] is not None, o['cmd'] is not None) if v)
    if not o['list'] and kinds != 1:
        say('agent-build: exactly one of --mod / --gradle / --cmd is required (see --help)')
        raise SystemExit(2)
    if o['wait'] is None:
        try:
            o['wait'] = float(os.environ.get('RAIDPACK_BUILD_WAIT', '1800'))
        except ValueError:
            o['wait'] = 1800.0
    return o


def clamp_rc(rc):
    try:
        rc = int(rc)
    except Exception:
        return 1
    if rc == 0:
        return 0
    return rc if 0 < rc <= 255 else 1


def main(argv):
    o = parse(argv)
    qd = queue_dir()
    if o['list']:
        return do_list(qd)
    if o['mod']:
        kind, args, cmd_text, label = 'mod', None, None, 'build-mod.bat (full build + deploy)'
    elif o['gradle'] is not None:
        kind, args, cmd_text = 'gradle', list(o['gradle']), None
        label = 'gradlew ' + ' '.join(args)
    else:
        kind, args, cmd_text = 'cmd', None, o['cmd']
        label = cmd_text[:120]
    snap = {}
    with locked_state(qd) as st:
        prune(st)
        seq = st['seq_next']
        st['seq_next'] = seq + 1
        tid = 't%d-%d-%s' % (seq, os.getpid(), '%04x' % random.randint(0, 0xFFFF))
        ticket = {
            'id': tid, 'seq': seq, 'pid': os.getpid(), 'kind': kind, 'args': args,
            'cmd': cmd_text, 'label': label, 'cwd': os.getcwd(), 'status': 'queued',
            'created': now(), 'seen_at': now(), 'started': None, 'finished': None,
            'exit_code': None, 'log': None, 'covered_by': None, 'child_pid': None, 'note': None,
        }
        st['tickets'][tid] = ticket
        snap['running'] = st['running']['ticket'] if st.get('running') else '-'
        snap['queued'] = sum(1 for t in st['tickets'].values() if t['status'] == 'queued')
    say('[agent-build] ticket %s queued: %s' % (tid, label))
    say('[agent-build] queue dir: %s; running: %s; queued: %d' % (qd, snap['running'], snap['queued']))
    outcome, data = wait_or_run(qd, tid, o['wait'], not o['no_foreign'], o['quiet'])
    if outcome == 'run':
        rc, logpath = execute_ticket(qd, ticket)
        print_tail(logpath, o['tail'])
        result = {'ticket': tid, 'status': 'done' if rc == 0 else 'failed',
                  'exit_code': rc, 'log': logpath}
        print_result(result, o['json'])
        return clamp_rc(rc)
    if outcome == 'covered':
        g = data
        say('[agent-build] covered by ticket %s (%s, exit %s); your request was '
            'created before that build started, so its changes are included'
            % (g['ticket'], g.get('label'), g.get('exit_code')))
        print_tail(g.get('log'), o['tail'])
        result = {'ticket': tid, 'status': 'covered', 'covered_by': g['ticket'],
                  'exit_code': g.get('exit_code'), 'log': g.get('log')}
        print_result(result, o['json'])
        return clamp_rc(g.get('exit_code', 1))
    reason = (data or {}).get('reason') if isinstance(data, dict) else None
    result = {'ticket': tid, 'status': 'abandoned', 'exit_code': 3}
    if reason:
        result['reason'] = reason
    if reason == 'running':
        say('[agent-build] wait timed out after %s: builds are forbidden while the game is running; '
            'close the game and re-run the same request' % ago(o['wait']))
    elif reason == 'unknown':
        say('[agent-build] wait timed out after %s: could not verify that the game is closed; '
            're-run the same request' % ago(o['wait']))
    else:
        say('[agent-build] wait timed out after %s; re-run the same request to try again'
            % ago(o['wait']))
    print_result(result, o['json'])
    return 3


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
