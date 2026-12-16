# Security Policy

## Reporting a Vulnerability

If you discover a security vulnerability in **IkarisMC** (such as command-whitelist bypasses, IP/rate-limit bypasses, or remote crash vectors):

1. **Do not open a public GitHub issue** with exploit details.
2. Report it privately via GitHub Security Advisories (`Security` → `Report a vulnerability`) on `https://github.com/IgrisYT1/IkarisMC`.
3. Include your IkarisMC version, Java version, plugin list, and steps to reproduce.

## Server Admin Safety Checklist

- **Never commit** your `ikaris/ikaris.yml` if it contains live Discord webhook URLs (`alerts.*-discord-webhook-url`).
- **Never share** `players/ip-history.json`, `players/player-ips.json`, or raw `logs/` publicly—they contain player IP addresses.
- Keep `security.cmd-whitelist-enabled: true` and `security.restrict-seed-command: true` enabled on public SMPs.
