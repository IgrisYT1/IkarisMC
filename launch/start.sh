#!/usr/bin/env bash
# IkarisMC launcher: picks heap size and GC flags from the machine/container it runs in.
# Override with:  IKARIS_RAM=3G ./start.sh      IKARIS_JAR=ikaris-server.jar ./start.sh
# Auto-restart support:  IKARIS_RESTART=1 ./start.sh   (relaunches after performance.auto-restart-hours or a crash;
#                        create a file named "stop" in this folder to end the loop)
set -u
cd "$(dirname "$0")" || exit 1
JAR="${IKARIS_JAR:-ikaris-server.jar}"

if [[ -z ${IKARIS_JAR:-} && ! -f $JAR && -f ../dist/ikaris-server.jar ]]; then JAR=../dist/ikaris-server.jar; fi
[[ -f $JAR && -r $JAR ]] || { echo "Missing or unreadable server jar: $JAR" >&2; exit 1; }
command -v java >/dev/null || { echo 'Java 25 is required.' >&2; exit 1; }
if [[ -n ${IKARIS_RAM:-} && ! $IKARIS_RAM =~ ^[1-9][0-9]{0,6}[MmGg]$ ]]; then
  echo 'IKARIS_RAM must be a positive whole size such as 1536M or 3G.' >&2; exit 2
fi

# ---- Java version guard (IkarisMC needs Java 25; older JVMs reject the flags below) --------------
JAVA_MAJOR=$(java -version 2>&1 | awk -F'[".]' '/version/ {print ($2=="1")?$3:$2; exit}')
if [ -z "${JAVA_MAJOR:-}" ] || [ "$JAVA_MAJOR" -lt 25 ] 2>/dev/null; then
  echo "[IkarisMC] Java 25 or newer is required (found: ${JAVA_MAJOR:-none}). Install it from https://adoptium.net/ and retry."
  exit 1
fi

# ---- CPU count (respects cgroup v1/v2 quota and cpuset) -----------------------------------------
CPUS=$(nproc 2>/dev/null || echo 1)
if [ -r /sys/fs/cgroup/cpu.max ]; then
  read -r Q P < /sys/fs/cgroup/cpu.max
  if [ "$Q" != "max" ] && [ "${P:-0}" -gt 0 ]; then
    C=$(( Q / P )); [ "$C" -lt 1 ] && C=1
    [ "$C" -lt "$CPUS" ] && CPUS=$C
  fi
elif [ -r /sys/fs/cgroup/cpu/cpu.cfs_quota_us ] && [ -r /sys/fs/cgroup/cpu/cpu.cfs_period_us ]; then
  Q=$(cat /sys/fs/cgroup/cpu/cpu.cfs_quota_us)
  P=$(cat /sys/fs/cgroup/cpu/cpu.cfs_period_us)
  if [ "${Q:-0}" -gt 0 ] && [ "${P:-0}" -gt 0 ]; then
    C=$(( Q / P )); [ "$C" -lt 1 ] && C=1
    [ "$C" -lt "$CPUS" ] && CPUS=$C
  fi
fi

# ---- Memory (MB): cgroup limit if present, otherwise physical RAM -----------------------------
mem_mb() {
  local bytes=""
  for f in /sys/fs/cgroup/memory.max /sys/fs/cgroup/memory/memory.limit_in_bytes; do
    [ -r "$f" ] && bytes=$(cat "$f") && break
  done
  if [ -z "$bytes" ] || [ "$bytes" = "max" ] || [ "${#bytes}" -gt 13 ]; then
    if [ -r /proc/meminfo ]; then
      awk '/MemTotal/ {printf "%d", $2/1024}' /proc/meminfo
    else
      sysctl -n hw.memsize | awk '{printf "%d", $1/1048576}'
    fi
  else
    echo $(( bytes / 1024 / 1024 ))
  fi
}

if [ -n "${IKARIS_RAM:-}" ]; then
  HEAP="$IKARIS_RAM"
  case "$HEAP" in *[Gg]) HEAP_MB=$(( ${HEAP%[Gg]} * 1024 ));; *[Mm]) HEAP_MB=${HEAP%[Mm]};; *) HEAP_MB=4096;; esac
else
  TOTAL=$(mem_mb)
  [[ $TOTAL =~ ^[0-9]+$ && $TOTAL -ge 768 ]] || { echo 'Insufficient or unknown memory. Check the host or set IKARIS_RAM.' >&2; exit 1; }
  # Leave room for metaspace, thread stacks and native buffers: max(768 MB, 25%).
  RESERVE=$(( TOTAL / 4 )); [ "$RESERVE" -lt 768 ] && RESERVE=768
  HEAP_MB=$(( TOTAL - RESERVE ))
  [ "$HEAP_MB" -lt 512 ] && HEAP_MB=512
  [ "$HEAP_MB" -gt 16384 ] && HEAP_MB=16384
  HEAP="${HEAP_MB}M"
fi

# ---- GC selection -------------------------------------------------------------------------------
# AppCDS: the JVM builds ikaris.jsa on the first run and reuses it, which shortens every later startup.
FLAGS=( -Xms"$HEAP" -Xmx"$HEAP" -XX:+UseCompactObjectHeaders -XX:+DisableExplicitGC
        -XX:+AutoCreateSharedArchive -XX:SharedArchiveFile=ikaris.jsa
        -XX:+PerfDisableSharedMem -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8 )

if [ "$CPUS" -le 1 ]; then
  # One core: the lowest-overhead collector, no concurrent GC threads fighting the tick thread.
  FLAGS+=( -XX:+UseSerialGC )
else
  FLAGS+=( -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=130
           -XX:+UnlockExperimentalVMOptions -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4
           -XX:G1MixedGCLiveThresholdPercent=90 -XX:G1RSetUpdatingPauseTimePercent=5
           -XX:SurvivorRatio=32 -XX:MaxTenuringThreshold=1 )
  if [ "$HEAP_MB" -ge 12288 ]; then
    FLAGS+=( -XX:G1NewSizePercent=40 -XX:G1MaxNewSizePercent=50 -XX:G1HeapRegionSize=16M
             -XX:G1ReservePercent=15 -XX:InitiatingHeapOccupancyPercent=20 )
  else
    FLAGS+=( -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M
             -XX:G1ReservePercent=20 -XX:InitiatingHeapOccupancyPercent=15 )
  fi
  # Few cores: keep GC from taking threads the tick loop needs.
  if [ "$CPUS" -le 2 ]; then
    FLAGS+=( -XX:ParallelGCThreads=2 -XX:ConcGCThreads=1 )
  elif [ "$CPUS" -le 4 ]; then
    FLAGS+=( -XX:ParallelGCThreads=3 -XX:ConcGCThreads=1 )
  fi
  # Pre-touching only helps when there is plenty of RAM; on small hosts it just delays startup.
  [ "$HEAP_MB" -ge 6144 ] && FLAGS+=( -XX:+AlwaysPreTouch )
fi

echo "[IkarisMC] Java=$JAVA_MAJOR CPUs=$CPUS heap=$HEAP jar=$JAR"
if [ "${IKARIS_RESTART:-0}" = "1" ]; then
  rm -f stop
  while true; do
    java "${FLAGS[@]}" -jar "$JAR" --nogui
    [ -f stop ] && break
    echo "[IkarisMC] Server stopped. Restarting in 10 seconds (create a file named 'stop' to cancel)..."
    sleep 10
    [ -f stop ] && break
  done
else
  exec java "${FLAGS[@]}" -jar "$JAR" --nogui
fi
