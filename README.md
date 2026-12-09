# Gala Client Companion Mod

The companion Minecraft mod for **Gala Client** ([galaclient.com](https://galaclient.com)), maintained by [STS Studio](https://stsstudio.org).

> **Open-Source Fork Notice:** This mod is a derivative fork of [Polyfrost's PolyPlus](https://github.com/Polyfrost/PolyPlus), licensed under the GNU General Public License v3.0 ([`LICENSE.md`](./LICENSE.md)). See [`NOTICE.md`](./NOTICE.md) and [`THIRD-PARTY-LICENSES.md`](./THIRD-PARTY-LICENSES.md) for upstream notices and dependency licenses.

---

## Supported Minecraft Versions

- **Minecraft 1.8.9** (Ornithe)
- **Minecraft 1.21.1 – 26.4** (Fabric: `1.21.1`, `1.21.4`, `1.21.5`, `1.21.8`, `1.21.10`, `1.21.11`, `26.1`, `26.2`, `26.3`, `26.4`)

Requires OneConfig, PolyCompose, Fabric Language Kotlin, and (on Fabric) Fabric API.

---

## Building from Source

### Requirements

- JDK **21+** (JDK **25** for 1.8.9 & 26.x)

### Commands

```sh
# Compile & package shaded jars across all Stonecutter targets
./gradlew buildAndCollect

# Compile a single target (example: 26.4 Fabric)
./gradlew :26.4-fabric:build
```

Collected jars are output under `build/libs/<mod.version>/`.

---

## Terms, Privacy & Independence

- Legal policies: [Terms of Service](https://galaclient.com/terms) · [Privacy Policy](https://galaclient.com/privacy) · [Third-Party Notices](https://galaclient.com/thirdparty)
- Support: [galaclient.com/tickets](https://galaclient.com/tickets)
- Licensed under **GNU General Public License v3.0** ([`LICENSE.md`](./LICENSE.md)).
- This project is independent and **not affiliated with or endorsed by** Polyfrost or Mojang/Microsoft.
