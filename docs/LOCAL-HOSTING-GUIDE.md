# Local Hosting & Multiplayer Guide

IkarisMC ships optional, pure-Java multiplayer helpers for **home/LAN/hotspot hosting** while leaving **normal cloud, VPS, and Pterodactyl/panel hosts 100% untouched**:

- Every local-hosting option defaults to `false`.
- Even if enabled, `IkarisLanBroadcaster` and UPnP **automatically skip** when running inside Docker, Kubernetes, or Pterodactyl containers so normal hosts never emit stray multicast or router packets.

## 1. Same Wi-Fi / Hotspot / LAN Party (Zero IP Typing)

Enable in `ikaris/ikaris.yml` (or toggle live without restarting):

```yaml
network:
  lan-broadcast: true
```

Live command:

```
/ikaris host lan on
/ikaris host lan off
```

Friends on the same Wi-Fi, Ethernet, or mobile hotspot will immediately see the server under **Multiplayer → LAN Worlds** (using vanilla UDP multicast `224.0.2.60:4445` with `TTL = 1`, so traffic never leaves your local network).

If a firewall blocks multicast, friends can still connect directly with the LAN address shown by `/ikaris host` (for example `192.168.1.25:25565`).

## 2. Internet Friends via Home Router (UPnP IGDv2 / IGDv1)

```yaml
network:
  auto-upnp: true
```

On boot, IkarisMC tries both **IGDv2** and **IGDv1** routers, opens your server TCP port automatically, cleans it up on shutdown, and prints your join address in console and `/ikaris host`.

### CGNAT Detection (Common on Jio / Airtel / ACT / Mobile Hotspots)

If your router reports a private or RFC 6598 CGNAT WAN IP (`100.64.0.0/10`, `10.x`, `172.16–31.x`, `192.168.x`), UPnP alone cannot make your server reachable from the internet. IkarisMC detects this automatically and warns you to use **Playit.gg** instead.

## 3. Internet Friends Behind CGNAT / USB Tethering (Playit.gg)

Run in-game or in console:

```
/ikaris playit
```

This atomically downloads the official `playit-minecraft-plugin.jar` into `plugins/`. Restart once and open the claim link shown in console to get your shareable `*.joinmc.link` address.

## 4. Basic Protection When Self-Hosting

```yaml
security:
  connection-throttle-per-ip: true
  max-connections-per-ip-per-sec: 1
```

## 5. Moving to a Normal VPS / Panel Host Later

No cleanup is needed! On Pterodactyl, Docker, or Kubernetes hosts, IkarisMC detects the container/panel environment and runs in clean **normal host mode** automatically. Keep `network.auto-upnp: false` and `network.lan-broadcast: false` for the cleanest logs.

## 6. Optional Live Web Dashboard (`network.metrics-*`)

IkarisMC ships an off-by-default single-page dark-mode Live Web Dashboard (TPS/MSPT/Smoothness SVG chart, RAM/GC bar, player pings, alerts, and Nether/End toggles):

```yaml
network:
  metrics-bind: "127.0.0.1"
  metrics-enabled: true
  metrics-port: 9100
  metrics-token: "put-a-long-random-password-here"
```

Run `/ikaris reload` (or restart) to start it live.

- **Local PC:** keep `metrics-bind: "127.0.0.1"` and open `http://127.0.0.1:9100/` (no port forwarding needed).
- **VPS / Panel with an extra port:** allocate 1 extra port in your host panel's **Network** tab, set `metrics-bind: "0.0.0.0"`, set `metrics-port` to that port, **always** set a strong `metrics-token`, then open `http://<server-ip>:<port>/` *(plain HTTP — prefer a reverse proxy or HTTPS tunnel for public access)*.
- **VPS with SSH (no extra firewall port):** keep `127.0.0.1:9100`, run `ssh -L 9100:127.0.0.1:9100 user@your-vps-ip`, and open `http://127.0.0.1:9100/`.
- **Zero-port HTTPS (Cloudflare Tunnel):** keep `127.0.0.1:9100` and run `cloudflared tunnel --url http://127.0.0.1:9100` for an instant HTTPS link without opening firewall ports.
- **Strict shared host (no extra port, no SSH, no tunnel):** the web page cannot be reached directly. Use `/ikaris perf`, `/ikaris report`, `/ikaris worlds`, `/ikaris about`, `/ikaris dimension`, and **outbound Discord webhook alerts** (`alerts.discord-webhook-*`), which work on every host. Run `/ikaris dashboard` anytime for exact copy-paste instructions.
