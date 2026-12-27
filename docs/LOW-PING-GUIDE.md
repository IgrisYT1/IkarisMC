# Low-Ping & Latency Guide

IkarisMC includes read-only ping and jitter telemetry (`IkarisPingMonitor` and `/ikaris ping [player]`) so you can tell whether high ping comes from **your server** or **the network**.

## What Java Server Software Can vs. Cannot Change

- **Can reduce (server-induced latency):** MSPT spikes, GC pauses, tick jitter, synchronous disk stalls (`sync-chunk-writes=true`), and outbound chunk flooding that saturates your host upload link.
- **Cannot reduce (physics & routing):** speed-of-light travel distance between the player and the server, ISP peering detours, player Wi-Fi loss, or relay hops.

A smooth server running at `10 ms` real CPU MSPT (`Bukkit.getTickTimes()`) only adds roughly `~5 ms` average server-side delay (`mspt × 0.5`). Any ping above that is network latency. IkarisMC also wraps `PlayerChunkSender#onChunkBatchReceivedByClient` via `IkarisChunkPacer` to gently scale down chunk batch size during bursts, jitter spikes, or high MSPT — keeping uploads responsive without reordering Netty packets.

## 1. Pick the Closest Server Region

Distance dominates Minecraft ping:

- **India players:** host in **Mumbai** (~15–45 ms), **Hyderabad/Chennai/Bengaluru** (~10–40 ms), or **Singapore** (~55–90 ms). EU servers are typically ~130–190 ms and US servers ~220–300 ms regardless of server optimization.
- **Self-hosting / tunnels:** direct port-forwarding or a nearby VPS wireguard tunnel beats long-distance free relay hops.

## 2. Enable TCP BBR on Linux Hosts

On Linux kernels 4.9+, BBR reduces latency spikes and bufferbloat under packet loss compared to older CUBIC defaults:

```bash
sudo tee /etc/sysctl.d/99-ikaris-bbr.conf <<'EOF'
net.core.default_qdisc=fq
net.ipv4.tcp_congestion_control=bbr
EOF
sudo sysctl --system
sysctl net.ipv4.tcp_congestion_control
```

Expected output: `net.ipv4.tcp_congestion_control = bbr`.

## 3. Tune `server.properties` for Latency

- **`network-compression-threshold=256`** (or `512` on fast CPUs/links).
  - Never use `0` (wastes CPU compressing tiny packets).
  - Use `-1` **only** behind a local Velocity/BungeeCord proxy (never on public direct connections without a proxy).
  - Values above `512` send larger packets that hurt slower or mobile connections.
- **`sync-chunk-writes=false`** on SSD/NVMe Linux hosts to avoid synchronous disk stalls during chunk saves.
- **`view-distance`**: keep it matched to your upload bandwidth (`8`–`10` on home/low-end links). Oversized chunk bursts fill modem/router queues (bufferbloat) and cause jitter spikes for everyone.

## 4. Network & Player-Side Checklist

- Prefer **Ethernet** over Wi-Fi on the host machine and avoid USB mobile tethering when possible.
- Close background downloads/uploads on a self-hosted connection.
- Optionally enable `alerts.discord-webhook-high-ping-alerts: true` (threshold `alerts.discord-webhook-high-ping-ms: 150`) or check the **Live Web Dashboard** player ping table (`network.metrics-enabled: true`).
- Use `/ikaris ping` to inspect:
  - **All players jump together + MSPT >= 40 ms or GC spike:** fix server lag first (`/ikaris perf`, `/ikaris hotspots`, `/ikaris phases`).
  - **Server MSPT < 25 ms + wide min/max gap (`max - min >= 80 ms`):** specific player routing/Wi-Fi issue.
  - **Server MSPT < 25 ms + everyone >= 120 ms:** host region / ISP routing distance.
  - **High jitter (`>= 25 ms`):** Wi-Fi, relay hop, or saturated upload link (bufferbloat).

## 5. Useful Commands

| Command | What it shows |
|---|---|
| `/ikaris ping` | Server-wide min/avg/p95/max ping, average jitter, server-induced ms, and diagnosis |
| `/ikaris ping <player>` | Per-player current, smoothed avg, min, max, jitter, and sample count |
| `/ikaris tune network` | Copy-paste `server.properties`, Paper anti-bufferbloat chunk limits, and Linux TCP BBR commands |
| `/ikaris hotspots` | Only shows real lag hotspots (healthy servers report none; use `/ikaris hotspots all` to browse busy non-lagging chunks) |
| `/ikaris doctor` | Read-only check of compression threshold, `sync-chunk-writes`, distances, and routing hints |
