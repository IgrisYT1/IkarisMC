# IkarisMC Documentation

Everything you need to configure, tune, build, and maintain **IkarisMC 1.2.3**.

| Guide | What it covers |
|---|---|
| [LOW-END-GUIDE.md](LOW-END-GUIDE.md) | Running smoothly on 1–2 vCPU / 1–4 GB hosts |
| [LOCAL-HOSTING-GUIDE.md](LOCAL-HOSTING-GUIDE.md) | Same-Wi-Fi LAN discovery, IGDv2/IGDv1 UPnP, CGNAT detection, Playit.gg & normal-host safety |
| [LOW-PING-GUIDE.md](LOW-PING-GUIDE.md) | Reducing server-induced latency, TCP BBR, compression tuning, and reading `/ikaris ping` |
| [CONFIG-AND-YAML-GUIDE.md](CONFIG-AND-YAML-GUIDE.md) | A–Z `ikaris/ikaris.yml` layout and direct two-way mirroring of every server YAML file (`server-yamls.*`) |
| [MULTITHREADING-AND-PERFORMANCE.md](MULTITHREADING-AND-PERFORMANCE.md) | CPU budget, lock-free thread pools, adaptive entity slicing, and signature smooth-TPS engines |
| [PLUGIN-COMPATIBILITY.md](PLUGIN-COMPATIBILITY.md) | Compatibility matrix for EssentialsX, LuckPerms, GrimAC, Vulcan, TAB, SkinsRestorer, Chunky, WorldGuard, ViaVersion |
| [IkarisMC-Features.md](../ikaris-server/src/main/resources/IkarisMC-Features.md) | Complete A–Z config key and command reference (also written to `ikaris/IkarisMC-Features.md` on boot) |
| [patches/README.md](../patches/README.md) | How bundled Leaf `ver/26.3` patches work |
| [CHANGELOG.md](../CHANGELOG.md) | Full release history |
| [CONTRIBUTING.md](../CONTRIBUTING.md) | Pull request rules and plugin/farm safety contract |
| [SECURITY.md](../SECURITY.md) | Vulnerability reporting and admin checklist |

## Highlights in 1.2.3

- **Live Web Dashboard** (`network.metrics-enabled: true` → `http://127.0.0.1:9100`)
- **Lag Shield** (`lag-guard.runaway-shield-enabled: true`) — per-chunk runaway pile-up protection
- **Vanilla+ QoL** (`IkarisVanillaPlus`) & **Bedrock 13-pose armor stands** (`gameplay.armor-stand-poses: true`)
- **Live Nether/End toggles** (`/ikaris dimension`) & **Identity card** (`/ikaris about`)
- **Live `PlayerChunkSender` batch pacing** & Paper `v3` defaults (`config-version: 10`)
