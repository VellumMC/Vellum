<p align="center"><img src="branding/vellum-256.png" alt="Vellum" width="160" height="160"></p>

# Vellum

A Minecraft mod loader that runs on a stock JVM. It loads Fabric and Quilt mods, weaves Mixins with its own weaver on the JDK ClassFile API,
and can reboot the whole game in-process (a "generation reboot") without closing the window, so mods can be added, changed or removed
without restarting Minecraft.

Status: early. The roadmap is in [ROADMAP.md](ROADMAP.md). Nothing here is a finished launcher yet; the entry points are the harness
loops in `harness/src` (`BootLoop` for a server, `ClientLoop` for a client).

## Build

JDK 25 is required.

```bash
./build.sh core    # compile the loader, build/vellum.jar
./build.sh test    # unit tests, no game files needed
./build.sh hooks   # compile the game hooks, needs Minecraft files (see below)
./build.sh         # all of the above
```

The game hooks compile against Minecraft, which this repository does not contain. Point `VELLUM_MC` at a folder holding
`client/client.jar` and `client/libraries/`, or fetch them from Mojang yourself:

```bash
python3 tools/fetch_minecraft.py --version 26.3 --out mc
```

That script is untested so far.

## Licence

LGPL-3.0-or-later, see [LICENSE](LICENSE). The GPL-3.0 text it builds on is in [LICENSES](LICENSES/GPL-3.0.txt). Third-party notices are in [NOTICE](NOTICE). The loader icons in `icons/`
keep their own licences, one file per icon.
