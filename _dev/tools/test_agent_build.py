#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Tests for agent_build.py. Run: py -3 test_agent_build.py

All builds are fakes: RAIDPACK_BUILD_MOD / RAIDPACK_GRADLEW point at
throwaway batch files in the temp queue dir. The real _dev/build-mod.bat
and _dev/gradlew.bat NEVER run here.
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
QUEUE = os.path.join(HERE, 'agent_build.py')
PY = [sys.executable]
results = []
failures = []


def check(name, cond, detail=''):
    print(('PASS' if cond else 'FAIL'), name, detail)
    if not cond:
        failures.append(name)


def load(qdir):
    p = os.path.join(qdir, 'state.json')
    if not os.path.exists(p):
        return {}
    with open(p) as f:
        return json.load(f)


def fresh_dir():
    d = tempfile.mkdtemp(prefix='abq-test-')
    os.makedirs(os.path.join(d, 'logs'))
    os.makedirs(os.path.join(d, 'running'))
    with open(os.path.join(d, 'gradlew.bat'), 'w') as f:
        f.write('@echo off\r\n')
        f.write('echo FAKE-GRADLE %*\r\n')
        f.write('exit /b 0\r\n')
    with open(os.path.join(d, 'build-mod.bat'), 'w') as f:
        f.write('@echo off\r\n')
        f.write('echo FAKE-MOD-BUILD %*\r\n')
        f.write('exit /b 0\r\n')
    with open(os.path.join(d, 'sleeper.py'), 'w') as f:
        f.write('import sys, time\n')
        f.write('print("SLEEPSTART", flush=True)\n')
        f.write('time.sleep(float(sys.argv[1]))\n')
        f.write('print("SLEEPDONE", flush=True)\n')
    with open(os.path.join(d, 'game-check.ps1'), 'w', encoding='utf-8-sig') as f:
        f.write("$state = ''\n")
        f.write("$stateFile = Join-Path $PSScriptRoot 'game.state'\n")
        f.write("if (Test-Path -LiteralPath $stateFile) { $state = ([IO.File]::ReadAllText($stateFile)).Trim() }\n")
        f.write("if ($state -eq 'running') { Write-Output 'fake game running'; exit 1 }\n")
        f.write("if ($state -eq 'unknown') { Write-Output 'fake game check failed'; exit 2 }\n")
        f.write("exit 0\n")
    return d


def set_game(q, state):
    p = os.path.join(q, 'game.state')
    if state is None:
        if os.path.exists(p):
            os.remove(p)
    else:
        with open(p, 'w') as f:
            f.write(state)


def make_env(q):
    env = dict(os.environ)
    env['RAIDPACK_BUILD_QUEUE_DIR'] = q
    env['RAIDPACK_BUILD_STALE_SEC'] = '2.5'
    env['RAIDPACK_BUILD_MOD'] = os.path.join(q, 'build-mod.bat')
    env['RAIDPACK_GRADLEW'] = os.path.join(q, 'gradlew.bat')
    env['RAIDPACK_GAME_CHECK_SCRIPT'] = os.path.join(q, 'game-check.ps1')
    return env


def client(q, args, wait='30', extra=None):
    env = make_env(q)
    if extra:
        env.update(extra)
    out = subprocess.run(PY + [QUEUE] + args + ['--wait', wait, '--quiet', '--json', '--no-foreign-check'],
                         capture_output=True, text=True, env=env, timeout=120)
    rec = {'args': args, 'exit': out.returncode}
    for line in out.stdout.splitlines():
        if line.startswith('{'):
            try:
                rec['json'] = json.loads(line)
            except ValueError:
                pass
    rec['stdout'] = out.stdout
    results.append(rec)
    return rec


def bg(q, args, wait='40'):
    return subprocess.Popen(PY + [QUEUE] + args + ['--wait', wait, '--quiet', '--json', '--no-foreign-check'],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, env=make_env(q))


def finish(p):
    try:
        out, _ = p.communicate(timeout=120)
    except subprocess.TimeoutExpired:
        p.kill()
        out = ''
    rec = {'exit': p.returncode}
    for line in out.splitlines():
        if line.startswith('{'):
            try:
                rec['json'] = json.loads(line)
            except ValueError:
                pass
    rec['stdout'] = out
    results.append(rec)
    return rec


def wait_until(cond, timeout=15):
    t0 = time.time()
    while time.time() - t0 < timeout:
        try:
            if cond():
                return True
        except Exception:
            pass
        time.sleep(0.15)
    return False


def queued_n(q):
    return sum(1 for t in load(q).get('tickets', {}).values() if t['status'] == 'queued')


def SLEEP(q, secs='3.5'):
    sleeper = os.path.join(q, 'sleeper.py')
    if ' ' in sleeper:
        sleeper = '"' + sleeper + '"'
    return '%s %s %s' % (sys.executable, sleeper, secs)


def scenario_single():
    print('== single ==')
    q = fresh_dir()
    try:
        r = client(q, ['--gradle', 'build', '--no-daemon'])
        check('single.e2e', r['exit'] == 0, r.get('stdout', '')[-400:])
        st = load(q)
        check('single.last_build', st.get('last_build', {}).get('args') == ['build', '--no-daemon'])
        check('single.done_once', sum(1 for t in st['tickets'].values() if t['status'] == 'done') == 1)
    finally:
        shutil.rmtree(q, ignore_errors=True)


def scenario_coalesce():
    print('== coalesce: blocker + 2 identical gradle + 1 mod ==' )
    q = fresh_dir()
    try:
        pb = bg(q, ['--cmd', SLEEP(q)])
        if not wait_until(lambda: bool(load(q).get('running')), 10):
            check('coalesce.setup', False)
            return
        p1 = bg(q, ['--gradle', 'build', '--no-daemon'])
        if not wait_until(lambda: queued_n(q) >= 1, 10):
            check('coalesce.setup2', False)
            return
        p2 = bg(q, ['--gradle', 'build', '--no-daemon'])
        if not wait_until(lambda: queued_n(q) >= 2, 10):
            check('coalesce.setup3', False)
            return
        p3 = bg(q, ['--mod'])
        wait_until(lambda: queued_n(q) >= 3, 10)
        rb, r1, r2, r3 = finish(pb), finish(p1), finish(p2), finish(p3)
        check('coalesce.exits', [r['exit'] for r in (rb, r1, r2, r3)] == [0, 0, 0, 0],
              [r['exit'] for r in (rb, r1, r2, r3)])
        st = load(q)
        tickets = st['tickets']
        shipped = [t for t in tickets.values() if t['label'] == 'gradlew build --no-daemon' and t['status'] == 'done']
        cov = [t for t in tickets.values() if t['label'] == 'gradlew build --no-daemon' and t['status'] == 'covered']
        check('coalesce.one_run_two_requests', len(shipped) == 1 and len(cov) == 1,
              'shipped=%d covered=%d' % (len(shipped), len(cov)))
        check('coalesce.covered_by_shipped', cov and cov[0]['covered_by'] == shipped[0]['id'])
        modt = [t for t in tickets.values() if t['kind'] == 'mod']
        check('coalesce.mod_ran_itself', modt and modt[0]['status'] == 'done' and not modt[0].get('covered_by'))
        check('coalesce.client_reports',
              r2.get('json', {}).get('status') == 'covered'
              and r2.get('json', {}).get('covered_by') == (shipped[0]['id'] if shipped else None)
              and r1.get('json', {}).get('ticket') == (shipped[0]['id'] if shipped else None)
              and r3.get('json', {}).get('status') == 'done',
              'r1=%s r2=%s r3=%s' % (r1.get('json'), r2.get('json'), r3.get('json')))
    finally:
        shutil.rmtree(q, ignore_errors=True)


def scenario_args():
    print('== args: different gradle args do not cover each other ==')
    q = fresh_dir()
    try:
        pb = bg(q, ['--cmd', SLEEP(q)])
        if not wait_until(lambda: bool(load(q).get('running')), 10):
            check('args.setup', False)
            return
        pa = bg(q, ['--gradle', 'build', '--no-daemon'])
        wait_until(lambda: queued_n(q) >= 1, 10)
        pbb = bg(q, ['--gradle', 'compileJava', '--no-daemon'])
        wait_until(lambda: queued_n(q) >= 2, 10)
        rb, ra, rbb = finish(pb), finish(pa), finish(pbb)
        st = load(q)
        tickets = st['tickets']
        check('args.no_coverage',
              not any(t['status'] == 'covered' for t in tickets.values()),
              [(t['label'], t['status']) for t in tickets.values()])
        check('args.both_done',
              any(t['label'] == 'gradlew build --no-daemon' and t['status'] == 'done' for t in tickets.values())
              and any(t['label'] == 'gradlew compileJava --no-daemon' and t['status'] == 'done' for t in tickets.values()))
    finally:
        shutil.rmtree(q, ignore_errors=True)


def scenario_timeout():
    print('== timeout: wait expiry exits 3 and abandons ticket ==')
    q = fresh_dir()
    try:
        long_sleep = SLEEP(q, '6')
        pb = bg(q, ['--cmd', long_sleep])
        if not wait_until(lambda: bool(load(q).get('running')), 10):
            check('timeout.setup', False)
            return
        r = client(q, ['--gradle', 'build', '--no-daemon'], wait='1.2')
        check('timeout.exit3', r['exit'] == 3, r['exit'])
        finish(pb)
        st = load(q)
        tk = [t for t in st['tickets'].values() if t['kind'] == 'gradle']
        check('timeout.ticket_abandoned', tk and tk[0]['status'] == 'abandoned', [(t['id'], t['status']) for t in st['tickets'].values()])
    finally:
        shutil.rmtree(q, ignore_errors=True)


def scenario_stale():
    print('== stale: dead owner slot is broken ==')
    q = fresh_dir()
    try:
        import importlib.util
        spec = importlib.util.spec_from_file_location('agent_build', QUEUE)
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        t0 = time.time() - 100
        with mod.locked_state(q) as st:
            st['tickets']['ghost'] = {
                'id': 'ghost', 'seq': 1, 'pid': 999999, 'kind': 'gradle',
                'args': ['build', '--no-daemon'], 'cmd': None, 'label': 'ghost',
                'cwd': None, 'status': 'running', 'created': t0, 'seen_at': t0,
                'started': t0, 'finished': None, 'exit_code': None, 'log': None,
                'covered_by': None, 'child_pid': None, 'note': None,
            }
            st['running'] = {'ticket': 'ghost', 'pid': 999999, 'claimed_at': t0, 'hb': 'ghost.hb'}
            st['seq_next'] = 2
        hb = os.path.join(q, 'running', 'ghost.hb')
        with open(hb, 'a'):
            pass
        os.utime(hb, (t0, t0))
        r = client(q, ['--gradle', 'build', '--no-daemon'], wait='15')
        check('stale.ran', r['exit'] == 0, r.get('stdout', '')[-400:])
        st = load(q)
        check('stale.ghost_failed', st['tickets']['ghost']['status'] == 'failed')
    finally:
        shutil.rmtree(q, ignore_errors=True)


def scenario_ghost_client():
    print('== ghost client: queued ticket of a dead client is skipped ==')
    q = fresh_dir()
    try:
        pb = bg(q, ['--cmd', SLEEP(q)])
        if not wait_until(lambda: bool(load(q).get('running')), 10):
            check('ghost.setup', False)
            return
        # zombie queued client: fake ticket, pid dead, seen_at old -> abandoned after 45s.
        # Shorten GHOST_SEC via env is not supported; instead backdate seen_at to 100s ago.
        import importlib.util
        spec = importlib.util.spec_from_file_location('agent_build', QUEUE)
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        t0 = time.time() - 100
        with mod.locked_state(q) as st:
            seq = st['seq_next']
            st['seq_next'] = seq + 1
            st['tickets']['zombie'] = {
                'id': 'zombie', 'seq': seq, 'pid': 999998, 'kind': 'gradle',
                'args': ['build', '--no-daemon'], 'cmd': None, 'label': 'zombie',
                'cwd': None, 'status': 'queued', 'created': t0, 'seen_at': t0,
                'started': None, 'finished': None, 'exit_code': None, 'log': None,
                'covered_by': None, 'child_pid': None, 'note': None,
            }
        pr = bg(q, ['--gradle', 'build', '--no-daemon'])
        rb, rr = finish(pb), finish(pr)
        st = load(q)
        check('ghost.zombie_abandoned', st['tickets']['zombie']['status'] == 'abandoned')
        real = [t for t in st['tickets'].values() if t['id'] != 'zombie' and t['kind'] == 'gradle']
        check('ghost.real_ran', rr['exit'] == 0 and real and real[0]['status'] == 'done')
    finally:
        shutil.rmtree(q, ignore_errors=True)


def scenario_game_block():
    print('== game: build waits while the game is running ==')
    q = fresh_dir()
    try:
        set_game(q, 'running')
        p1 = bg(q, ['--gradle', 'build', '--no-daemon'], wait='40')
        p2 = bg(q, ['--mod'], wait='40')
        if not wait_until(lambda: queued_n(q) >= 2, 10):
            check('game.setup', False)
            return
        time.sleep(1.2)
        st = load(q)
        check('game.no_build_while_running',
              not st.get('running') and not st.get('last_build'),
              'running=%s last_build=%s' % (st.get('running'), st.get('last_build')))
        set_game(q, None)
        r1, r2 = finish(p1), finish(p2)
        check('game.exits', [r1['exit'], r2['exit']] == [0, 0], [r1['exit'], r2['exit']])
        st = load(q)
        # A full mod build may legitimately cover the queued gradle request.
        check('game.both_done',
              any(t['kind'] == 'gradle' and t['status'] in ('done', 'covered') for t in st['tickets'].values())
              and any(t['kind'] == 'mod' and t['status'] == 'done' for t in st['tickets'].values()),
              [(t['kind'], t['status']) for t in st['tickets'].values()])
    finally:
        shutil.rmtree(q, ignore_errors=True)


def scenario_game_timeout():
    print('== game timeout: wait expiry while game is running or state unknown ==')
    q = fresh_dir()
    try:
        set_game(q, 'running')
        r = client(q, ['--mod'], wait='1.5')
        check('game_timeout.exit3_running',
              r['exit'] == 3 and r.get('json', {}).get('reason') == 'running',
              r.get('stdout', '')[-400:])
        st = load(q)
        tk = [t for t in st['tickets'].values() if t['kind'] == 'mod']
        check('game_timeout.note_running',
              tk and tk[0]['status'] == 'abandoned' and 'game is running' in (tk[0].get('note') or ''),
              tk and tk[0].get('note'))
        check('game_timeout.no_build_running', not st.get('last_build'))
        set_game(q, 'unknown')
        r = client(q, ['--mod'], wait='1.5')
        check('game_timeout.exit3_unknown',
              r['exit'] == 3 and r.get('json', {}).get('reason') == 'unknown',
              r.get('stdout', '')[-400:])
        st = load(q)
        check('game_timeout.no_build_unknown', not st.get('last_build'))
        set_game(q, None)
        r = client(q, ['--gradle', 'build', '--no-daemon'])
        check('game_timeout.recovers_after_close', r['exit'] == 0, r.get('stdout', '')[-400:])
    finally:
        shutil.rmtree(q, ignore_errors=True)


def main():
    scenario_single()
    scenario_coalesce()
    scenario_args()
    scenario_timeout()
    scenario_stale()
    scenario_ghost_client()
    scenario_game_block()
    scenario_game_timeout()
    print('checks failed:', failures)
    print('results entries:', len(results))


if __name__ == '__main__':
    main()
