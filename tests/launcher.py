from pathlib import Path
import os
import subprocess
from tempfile import TemporaryDirectory

# Validates launch/start.sh syntax, Java 25+ acceptance (including Java 26), and GC flag selection.
root = Path(__file__).resolve().parents[1]
start_sh = root / 'launch/start.sh'
subprocess.run(['bash', '-n', str(start_sh)], check=True)

with TemporaryDirectory() as d:
    tmp = Path(d)
    jar = tmp / 'ikaris-server.jar'
    jar.write_bytes(b'dummy')
    bin_dir = tmp / 'bin'
    bin_dir.mkdir()
    fake_java = bin_dir / 'java'
    fake_java.write_text('''#!/usr/bin/env bash
if [[ "${1:-}" == "-version" ]]; then
  echo "openjdk version \\"${FAKE_JAVA_VER:-25.0.1}\\" 2026-01-01" >&2
  exit 0
fi
printf 'ARGS:%s\\n' "$*"
''')
    fake_java.chmod(0o755)
    fake_nproc = bin_dir / 'nproc'
    fake_nproc.write_text('#!/usr/bin/env bash\necho "${FAKE_CPUS:-4}"\n')
    fake_nproc.chmod(0o755)

    def run_sh(fake_ver, fake_cpus, ram, restart='0'):
        env = os.environ.copy()
        env['PATH'] = f"{bin_dir}:{env['PATH']}"
        env['FAKE_JAVA_VER'] = fake_ver
        env['FAKE_CPUS'] = str(fake_cpus)
        env['IKARIS_RAM'] = ram
        env['IKARIS_JAR'] = str(jar)
        env['IKARIS_RESTART'] = restart
        if restart == '1':
            (root / 'launch/stop').write_text('')
        try:
            return subprocess.run(['bash', str(start_sh)], env=env, capture_output=True, text=True)
        finally:
            if restart == '1':
                (root / 'launch/stop').unlink(missing_ok=True)

    # Reject Java 21
    r21 = run_sh('21.0.5', 4, '2G')
    assert r21.returncode != 0 and 'Java 25 or newer' in r21.stdout, r21.stdout + r21.stderr

    # Accept Java 25 and Java 26+ (even with IKARIS_RESTART=1!)
    r25 = run_sh('25.0.1', 4, '4G')
    assert r25.returncode == 0, r25.stdout + r25.stderr
    assert '-XX:+UseG1GC' in r25.stdout and '-XX:G1HeapRegionSize=8M' in r25.stdout, r25.stdout

    r26 = run_sh('26.0.0', 2, '14G')
    assert r26.returncode == 0, r26.stdout + r26.stderr
    assert '-XX:G1HeapRegionSize=16M' in r26.stdout and '-XX:+AlwaysPreTouch' in r26.stdout, r26.stdout
    assert '-XX:G1NewSizePercent=30' not in r26.stdout, f"duplicate G1NewSizePercent flag: {r26.stdout}"
    assert '-XX:G1NewSizePercent=40' in r26.stdout, r26.stdout

    # 1 CPU uses SerialGC
    r1 = run_sh('25.0.1', 1, '1536M')
    assert r1.returncode == 0 and '-XX:+UseSerialGC' in r1.stdout, r1.stdout + r1.stderr

    # Invalid IKARIS_RAM rejected
    bad_ram = run_sh('25.0.1', 2, '0G')
    assert bad_ram.returncode != 0, bad_ram.stdout + bad_ram.stderr

print('Launcher checks passed')
