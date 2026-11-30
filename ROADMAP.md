# Vellum roadmap

Stock JVM, own loader, runs Fabric/Quilt jars, hot reload.

## Done
- [x] Design: loader-owned model, generated shell classes, one `Linker`, two reload modes
- [x] Server reboot loop: MC 26.3, 20 generations in one JVM, flat
- [x] GC-root tool for heap dumps (`harness/src/HprofRoots.java`)
- [x] Server boot-time breakdown (about 2.0 s per generation)
- [x] Run under production server flags (JDK 25, 2 GB): unloads, lags 3-4 generations

## 1. Server boot speed
- [ ] Prebuilt uncompressed class archive (mmap), no jar reads or runtime rewrite
- [ ] Verify once at cache build, skip at boot
- [ ] Test JDK AOT/CDS cache against a custom loader, keep or drop
- [ ] Snapshot decoded datapacks (advancements, recipes)
- [ ] Unload without `System.gc()`; recheck without `DisableExplicitGC`
- [ ] Explain the ~15 extra classes per cycle
- [ ] Fabric baseline: same pack on Fabric Loader, compare boot time

## Order (2026-11-28)
1. Pack work (real modpack weaves and runs)  2. Reload screen and world-load bar  3. Model and Linker

## 2. Loader core (server first)
- [ ] Turn the harness into the loader: generation boot/teardown API, base layer vs generation layer rules
- [ ] Global-state tracker by owner (System streams, handlers, hooks, JFR, threads, executors)
- [ ] Class model format and serializer (today: the model is the woven class bytes, per-method fingerprints)
- [x] Resource reload on mod jar change (assets and data; client pack reload plus integrated server reload)
- [x] Shell mod classes (ModClassLoader), live swap on mod jar change (`-Dvellum.live=<ids|*>`, snapshots, watcher, refuses mixin/config/structure changes)
- [ ] Cache generated impl classes across generations (cold shell boot is 3x slower)
- [x] Shell classes + `Linker` trial build: swap one method 200x (unit test, then live in the server with all of net.minecraft shelled)
- [ ] Field slots and migration between generations
- [x] Registration journal by owner mod (registries, events, keybinds), per-mod plan (live or reboot)
- [ ] Planner: partial reload vs generation reboot vs emergency restart

## 3. Mods
- [ ] Per-mod compatibility class: supported in-process, or needs a full JVM restart (fallback, workaround preferred): MixinSquared users, bundled real MixinExtras, ViaFabricPlus
- [x] Test mod: `mods/*.jar`, `fabric.mod.json`, entrypoints, per-mod loader
- [ ] Mod config and a mods folder per game directory; mod load order and dependency check
- [x] Load one real Fabric mod jar: ferritecore on the server, 3 generations flat
- [x] Fabric Loader API surface (`net.fabricmc.loader.*`) and `VellumLoader`
- [x] Real mods on the client in a world: ferritecore, morechathistory, 3 generations flat
- [ ] Widen protected/private game members referenced from copied handlers (Mixin does; today needs -XX:-BytecodeVerificationRemote)
- [x] Dependency check with a clear error, load order (`vellum.deps.Resolver`, strict by default, `VELLUM_TOLERANT` drops the failing mods)
- [x] Whole pack reaches the main menu on the client (181 mods, menu in 9 s, no verifier flag)
- [x] Whole pack: old generation freed (3 generations in a world, 8.9k classes flat after teardown)
- [ ] Per-mod compatibility class for stubborn threads (today: generic fixes, FsWatcher watch service close, timers stopped)
- [x] Whole pack in a world: title screen, then world join, in-world in 17 s (53.9k classes, 507 MB)
- [ ] More real mods (sodium, iris, modmenu, fabric-api); nested jars; language adapters
- [ ] Fabric API on top
- [x] Mixin weaver: `@Inject` (all points, cancel, locals, ctor, clinit), `@Redirect`, `@ModifyArg(s)`, `@ModifyVariable`, `@ModifyConstant`
- [x] Mixin merge: `@Shadow`, `@Overwrite`, `@Unique`, `@Intrinsic`, `@Mutable`, `@Accessor`, `@Invoker`, interface and soft-interface mixins
- [x] MixinExtras: `@WrapOperation`, `@ModifyExpressionValue`, `@ModifyReturnValue`, `@WrapWithCondition`, `@WrapMethod`
- [x] Mixin config: priority, `required`, `defaultRequire`, config plugin (no `preApply`/`postApply`)
- [x] MixinExtras: `@Local` (and Ref types), `@Share`, `@Cancellable`, `@Expression`/`@Definition`, wrap chains
- [x] Mixin: `require`/`expect`/`allow` counting for all kinds, Redirect conflict rule
- [ ] Mixin: sugar on inner chained `@WrapOperation` handlers and on `@WrapMethod`
- [x] Mixin: config plugin `preApply`/`postApply` through ASM 9.11 (`harness/lib`), Mixin service stand-in
- [x] Mixin: `@Redirect` array get/set/length, accessor matching an existing target method
- [ ] Mixin: `@Expression` gaps (`&&`, `||`, `!`, ternary, compound assignment, string concat, `id` filtering)
- [ ] Mixin: run a real mod's mixins (real Mixin annotation jar)
- [x] Mixin: live handler changes (re-weave targets of a changed mixin, swap through the Linker; refused when structure, targets or member widening change)
- [ ] Mixin: re-weave only classes whose mixin set changed (toggle without rebooting everything)
- [ ] Nested jars, access wideners
- [ ] Quilt jars
- [ ] Vellum core hook surface: loader-owned events fired from vanilla hook points (registries, ticks, blocks, entities, rendering, input, commands, networking)
- [ ] NeoForge adapter on the core: `neoforge.mods.toml`, mod event bus and lifecycle, `net.neoforged` API subset
- [ ] NeoForge registries (`DeferredRegister`), config, networking payloads, per-generation teardown
- [ ] NeoForge mods that depend on Fabric API: alias the dependency ids to the real Fabric API jar already loaded (one copy per generation, never the Forgified port); read Sinytra ForgifiedFabricAPI as reference after checking its licence
- [ ] Energy and fluid conversion between the Fabric and NeoForge systems (different APIs for both)
- [ ] Multi-loader jars (both `fabric.mod.json` and `neoforge.mods.toml`): the modpack decides which side loads
- [ ] Run a real small NeoForge mod end to end (Fabric API stays the real jar on the Fabric side)
- [ ] Toggle a mod live (partial), then via generation reboot
- [ ] Connected player survives or reconnects across a server reboot

## 4. Client
- [x] Client harness: kept window, LWJGL/SDL in base layer, 3 generations in one JVM
- [x] Second boot in one process (window persists, GL context recreated)
- [x] Free the old client generation (menu: flat over 6 cycles)
- [x] Reboot test inside a singleplayer world (3 cycles flat, rejoins via quick-play)
- [ ] Teardown waits for generation worker threads (unfocused window kept an extra generation sometimes)
- [x] Reboot while connected to a server, then rejoin (session captured before the reload, restored once after the title screen, no retries)
- [ ] Longer in-world runs (20 cycles), moving player, loaded chunks, GUI screens open
- [x] Reload screen: loader-owned "Reloading" progress bar in the kept window between generations (SDL renderer, base layer)
- [x] During a Vellum reload only: hide every vanilla screen and show the same bar with the status as text (normal world loads keep the vanilla screen)

- [x] Class bytes cache across generations (rewrite and weave skipped), owner index for mod classes
- [x] HTTP replay cache (mod startup fetches replayed at reboot)
- [ ] Model-data cache (blockstates, models, bake inputs); texture/atlas cache measured negligible (atlas stage 0.25 s)
- [ ] Replace the harness reflection hacks with loader-owned tracking (callbacks, executors, statics)

## 5. Product
- [x] Launcher entry (`vellum.launch.ClientMain`, `ServerMain`): runs on top of the player's own Minecraft from the classpath (checked: release-style server jar, client jar with a Prism-like classpath)
- [ ] Release workflow: `vellum-client` and `vellum-server` jars plus a Prism component JSON (written, never run on GitHub; needs a Prism import test)
- [ ] GUI installer jar (Swing, client and server tabs): official launcher profile, patched Prism build, server folder setup with an optional Mojang download after the EULA is accepted
- [x] Prism patch in its own repo `vellum-prism` (GPL-3, patches against Prism 11.1.1, `gen-meta.py`, `build.sh`; apply-checked only, never built or run)
- [x] Release workflow publishes the Prism metadata into VellumMC/vellummc.github.io (`meta/`, needs a `PAGES_TOKEN` secret, never run)
- [ ] CI for the Prism patch: check it still applies to the newest Prism release
- [ ] Modrinth launcher compatibility
- [ ] Mod set sync between client and server
- [x] Configurable server-requested mod install (off by default; login query, HTTP file server, hash chain, per-server profile, reload and rejoin): a server can ask clients to install mods before they connect (client asks first, then fetch, verify, reload, connect); options configurable by the server owner and the player
- [x] Packs shared by id (`.vellum/packs/<id>`), "switch" answer when a pack is installed but not active
- [x] Status ping extension (`vellum` field: loader, pack, mods), server list line with pack and loader icons, vanilla/fabric guess for other servers
- [x] Vellum button on the title screen (stub screen lists installed packs)
- [x] Modpacks core: `.mrpack` parse and validate, Modrinth API client, hash-checked installer into `.vellum/packs` (fake-server tests only, never run against the real API)
- [ ] Modpack manager in the Vellum menu: list, download, load and play a pack (the pack names its loader and Minecraft version)
- [ ] Leaving a pack server: unload its pack at the next connect to a server without one
- [ ] Vellum settings screen (auto-install options, packs, per-pack remove)
- [x] Licence (LGPL-3.0-or-later), notices, README, `build.sh`, GitHub Actions build, loader icons
- [ ] Docs
- [x] Installer metadata: `meta/v1/versions.json` (client and server jars with checksums, Minecraft versions, Prism component path), written by the release workflow into the site repo
- [ ] Verify `tools/fetch_minecraft.py`
