# Security Policy

## Reporting a Vulnerability

If you discover a security vulnerability in **IkarisMC** (such as command-whitelist bypasses, IP/rate-limit bypasses, or remote crash vectors):

1. **Do not open a public GitHub issue** with exploit details.
2. Report it privately via GitHub Security Advisories (`Security` → `Report a vulnerability`) on `https://github.com/IgrisYT1/IkarisMC`.
3. Include your IkarisMC version, Java version, plugin list, and steps to reproduce.

## Server Admin Safety Checklist

- **Never commit** your `ikaris/ikaris.yml` if it contains live Discord webhook URLs (`alerts.*-discord-webhook-url`) or a live `network.metrics-token`.
- **Never share** `players/ip-history.json`, `players/player-ips.json`, or raw `logs/` publicly—they contain player IP addresses.
- **Protect the Live Web Dashboard:** keep `network.metrics-bind: "127.0.0.1"` unless you need remote access, and **always** set a strong random `network.metrics-token` before exposing it (it serves plain HTTP and can toggle Nether/End via `POST /api/dimension`). Prefer an SSH tunnel or HTTPS reverse proxy.
- Keep `security.cmd-whitelist-enabled: true` and `security.restrict-seed-command: true` enabled on public SMPs.
