# Configuration & Universal Server YAML Access

`ikaris/ikaris.yml` is the single control plane for IkarisMC. On every load and `/ikaris reload`, it is formatted with banner headings, sections in **A–Z order** (with `experimental-unsafe` always last below its warning banner), and keys sorted **A–Z** inside every section.

## Section Order (A–Z)

1. `alerts` — Discord webhooks (alt, anti-cheat, emergency save, grief, TPS)
2. `display` — Tab ping indicator
3. `gameplay` — Doors, anvils, spawners, item frames, grief toggles
4. `lag-guard` — Emergency MSPT spike protections
5. `logging` — Categorized async audit logs & retention
6. `network` — Optional UPnP port forwarding
7. `performance` — Hardware profile, load governor, threading, AI optimizer, watchdog, chunk timing
8. `security` — Command whitelist, seed protection, per-IP login throttle
9. `server-yamls` — **Direct two-way mirror of every server YAML file**
10. `world-rules` — Legacy compatibility mirror (kept for older configs)
11. `experimental-unsafe` — Kept `false` by default for 100% plugin & farm safety

## Direct Access to Every Server YAML File (`server-yamls.*`)

IkarisMC automatically discovers and mirrors every server YAML file into `ikaris/ikaris.yml` under `server-yamls.<alias>.*`:

| Server File | Mirror Section in `ikaris/ikaris.yml` |
|---|---|
| `bukkit.yml` | `server-yamls.bukkit.*` |
| `commands.yml` | `server-yamls.commands.*` |
| `help.yml` | `server-yamls.help.*` |
| `permissions.yml` | `server-yamls.permissions.*` |
| `pufferfish.yml` | `server-yamls.pufferfish.*` (if present) |
| `purpur.yml` | `server-yamls.purpur.*` |
| `spigot.yml` | `server-yamls.spigot.*` |
| `config/<name>.yml` | `server-yamls.<name>.*` (includes `leaf-global`, `paper-global`, `paper-world-defaults`, `gale-global`, `gale-world-defaults`, and any custom config YAML) |
| `<world>/paper-world.yml` | `server-yamls.<world>-paper-world.*` |
| `<world>/gale-world.yml` | `server-yamls.<world>-gale-world.*` |

> `plugins/` is intentionally **excluded** because plugins can store tens of thousands of playerdata files and private credentials.

## Commands

- `/ikaris yaml list` — Lists every discovered server YAML file, its `server-yamls.<alias>` path, and mirrored key count.
- `/ikaris yaml sync` — Imports newly added keys from disk and pushes any `ikaris.yml` edits back atomically.
- `/ikaris reload` — Reloads `ikaris/ikaris.yml`, syncs all server YAML files two-way, and applies profile changes if changed.
- `/ikaris help [section]` — Shows a concise toggle summary or every sorted key in one section (reads from memory; zero disk I/O).

All writes to `ikaris/ikaris.yml`, `players/cmd-whitelist.json`, mirrored server YAML files, and profile markers are **atomic** (temp file + replace/atomic move) so crashes never leave half-written configs.
