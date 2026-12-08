# Architecture

This document describes how the Iris source is organized, which rules hold the layout in place, and how to change code without breaking those rules. The [README](README.md) covers building and running Iris.

## Modules

The root Gradle build holds `spi`, `core`, `core:agent`, `probe`, the Bukkit plugin and the NMS modules. The three mod loaders build outside it.

| Module | What lives there | May depend on |
|---|---|---|
| `spi` | The interfaces a platform implements: `IrisPlatform`, `PlatformScheduler`, `PlatformRegistries` and the rest, the `IrisPlatforms` and `IrisServices` holders, and the wire format of the client/server channel. Ships as `iris-spi`. | VolmLib `native-api` only |
| `core` | Pack model and loading, generation, structures, worlds, studio, commands. All logic that does not need a specific server. | `spi`, VolmLib, compile-only Paper API |
| `core:agent` | The Java instrumentation agent (`Installer`). Core bundles its jar as `agent.jar`. | Nothing |
| `probe` | Headless tools that build a real engine over a real pack on a stub platform (`StubPlatform`): `genProbe`, `genDiff` and the hydrology, cave and transition probes. | `core` |
| `adapters/bukkit/plugin` | The Bukkit and Paper plugin: `IrisRuntime`, Bukkit implementations of core's ports, commands and integrations that need Bukkit. Its classes use the same package names as core because both end up in one jar. | `core` (compile-only), Paper API, plugin APIs |
| `adapters/bukkit/nms/v26_2_R1`, `v26_3_R1` | One module per supported server internals version, built on a Paper dev bundle and VolmLib's `native-<version>` binding. They hold tests that run Iris against real server classes; `v26_3_R1` also has an `offline` source set of headless tools. Tests written once in `nms/shared` are rewritten for older versions by `src/test/source-replacements.json`. | `core`, `probe` (tests) |
| `adapters/modded-common` | Shared Fabric, Forge and NeoForge code: the modded platform, scheduler, dimension handling, commands and the shared test suite. Not a Gradle project; each loader build adds its source directories. | `core`, `spi`, Minecraft |
| `adapters/client-common` | Client HUD, map and world-type screens, added to each loader build the same way. | `core`, `spi`, modded-common, Minecraft |
| `adapters/fabric`, `forge`, `neoforge` | Standalone Gradle builds, one per loader. Each includes the root build to substitute `art.arcane:core` and `art.arcane:spi`. `gradle/mod-targets.json` lists the Minecraft versions. | `core`, `spi`, the shared adapter sources |
| `buildSrc` | Gradle task types used by the build scripts: the PMD baseline, the coverage floor, the Bukkit and modded artifact verifiers, the modded build runner, the API generator and the generation build revision. | Gradle API |

Nothing in `spi` or `core` depends on an adapter. The Bukkit and modded adapters do not depend on each other, with one exception: the `v26_3_R1` offline tools compile three modded-common sources.

## Layers inside core

`PackageLayeringGateTest` sorts core's packages into layers, bottom to top. A package may link to its own layer or a lower one. A link to a higher layer is a back-edge. The most specific entry decides a package's layer, so `pack.schema` sits in "pack model core" while the rest of `pack` sits in "pack tooling".

| Layer | Packages |
|---|---|
| 1. foundation | root package, `configuration`, `localization`, `generation.concurrent`, `generation.simd`, `generation.cache`, `platform.reflect`, `platform.registry` |
| 2. pack model core | `pack.schema`, `pack.value`, `pack.loading`, `pack.validation`, `generation.geometry` |
| 3. structures | `structure` |
| 4. generation | `generation` |
| 5. world | `world` |
| 6. pack tooling | `pack` |
| 7. studio | `studio` |
| 8. platform entry points | `platform`, `integration`, `diagnostics` |
| 9. commands | `command` |

The test reads class files, so imports, fully qualified names, signatures and annotations all count as links. It counts back-edges once per pair of top-level types. The back-edges that existed when the gate arrived are listed per package pair in the test's `BACK_EDGE_LEDGER`. A new back-edge fails the test, and so does a ledger count higher than what the code still has. A new package must be added to `LAYERS`.

To fix a back-edge, move the type to the layer it belongs to, or give the lower layer an interface that the upper layer implements.

## The platform boundary

Core reaches the server through the SPI and through ports it owns:

- `IrisPlatform` is the root service each platform provides. One adapter binds it in `IrisPlatforms` at startup. Platform collaborators register in `IrisServices`.
- `PlatformScheduler` is the scheduling backend. `BukkitScheduler` in the plugin and `ModdedScheduler` in modded-common implement it. Core classes that are handed a scheduler take core's `TaskScheduler`; on Bukkit, `RegionScheduler` extends it with region-thread routing for Folia.
- Ports are interfaces in core for actions only the server can perform. `StudioWorldPort` is one: `StudioOpenCoordinator` in core decides when a studio world is created or closed, and `BukkitStudioWorlds` in the plugin performs it.

Each platform has one composition root that builds its object graph and hands out dependencies:

- Bukkit: `IrisRuntime` in the plugin builds the long-lived graph once and the service graph on every enable, then hands lifecycle calls to `RuntimeStartup` and `RuntimeShutdown`.
- Modded: `ModdedEngineBootstrap` binds a `BoundRuntime` that owns the `ModdedPlatform`, the service manager, the protocol sessions and the command tree.

The rule: logic another platform could use stays in core, behind a port if it needs the server. An adapter holds only the glue that calls one platform's API. When Bukkit-only code leaves core, it moves to `adapters/bukkit/plugin` under the same package name, so the shipped jar and its name-based lookups do not change.

No core source imports `org.bukkit` or `net.minecraft`, and both `core/purity-allowlist.txt` and `core/minecraft-purity-allowlist.txt` are empty. Bukkit code lives in `adapters/bukkit/plugin`. Core main still compiles against paper-api. VolmLib types that core builds on, such as `Matter`, `MatterSlice` and `BlockPosition`, name Bukkit types in their signatures, and javac needs those classes to compile core. Until VolmLib drops them, `BukkitFreePackageGateTest` holds the boundary instead of the compiler.

## Gates

Every ledger, baseline and allowlist below only shrinks. A change may lower a number or remove a row. It may not add a row or raise a number. When code moves, its row moves with it under the new key, at the same value or lower.

| Gate | What it protects | Command |
|---|---|---|
| `-Xlint:all -Werror` | Every project in the root build compiles without warnings. | any compile, `./gradlew check` |
| PMD baseline | Method and class size (NCSS), cyclomatic complexity, parameter count, empty catches, catching `Throwable`, unused private members. `config/pmd/baseline.tsv` lists the violations that predate the rules, keyed by rule, type and symbol. | `./gradlew pmdBaselineCheck` (part of `check`); `./gradlew pmdBaselineShrink` after an improvement |
| Coverage floors | JaCoCo instruction and branch coverage of `art.arcane.iris` classes, per module, in `config/coverage/core-floor.properties` and `bukkit-plugin-floor.properties`. A check fails when a ratio drops more than 0.0010 below its floor. Not part of `check`, because the agent slows the tests down. | `./gradlew :core:coverageFloorCheck :adapters:bukkit:plugin:coverageFloorCheck`; `coverageFloorRaise` on the same module records a higher floor |
| Purity allowlists | No new core file imports `org.bukkit` or `net.minecraft`. | `./gradlew :core:bukkitPurityRatchet :core:minecraftPurityRatchet` (part of `:core:check`) |
| `GlobalLookupLedgerTest` | Counts process-wide lookups (`IrisServices`, `IrisPlatforms`, `IrisSettings.get()`, `IrisToolbelt`, `INMS.get()`, `Iris.instance`, `Scheduler`) per source file in core, the Bukkit plugin and modded-common, against `config/purity/global-lookups.tsv`. Rows are keyed by the path below `src/main/java`. | `./gradlew :core:test` |
| `SchemaBuilderIdentityTest` | The digest of the pack JSON schema. A refactor must not change it. | `./gradlew :core:test` |
| `verifyBukkitArtifact` | The shipped Bukkit jar has every entry reached only by name (NMS bindings, kernels, agent, command handlers, mantle components), no dangling class references, and correct relocations. | `./gradlew verifyBukkitArtifact` (part of `buildBukkit`) |
| Modded verify | Builds, tests and checks one loader jar: required entries are present, and no class has a Bukkit supertype unless it is on the core allowlist, under the Bukkit platform package, or from VolmLib. | `./gradlew verifyFabric26_3` and the other `verify<Loader><version>` tasks; `buildFabric`, `buildForge`, `buildNeoforge` for the default version; `verifyModdedMatrix` for all |
| genProbe signature | World output. `genProbe` generates chunks on a real pack and prints `IRIS_GENPROBE_RESULT ... signature=<hash>`. The signature is deterministic for a given pack, dimension, seed, thread count and chunk counts. | `./gradlew :probe:genProbe -PprobePack=<absolute path> -PprobeDimension=<key>` |

The purity tests in `core/src/test/java/art/arcane/iris/purity` run with `:core:test`:

- `PackageLayeringGateTest`: the layer order above.
- `BukkitFreePackageGateTest`: no core class links to an `org.bukkit` type in its constant pool, descriptors or signatures.
- `StaticLookupGateTest`: cleaned packages receive settings, platform and services from whoever builds them instead of looking them up.
- `PackRuntimeStateGateTest`: pack objects hold only configuration; engine-derived state such as seeded noise lives in runtime objects the engine owns.
- `PackTypeBukkitPurityGateTest`: every pack type loads and runs its Gson operations on a class loader with no Bukkit, which is what the mod loaders do.
- `CoreProcessStreamPurityGateTest`: core never writes to `System.out`, `System.err` or `printStackTrace()`; it reports through `IrisLogging`.
- `MinecraftGsonFloorTest`: core only uses Gson API that the oldest mod target's Minecraft ships.
- `SwallowedFailurePolicyTest`: lifecycle, runtime, safeguard, service and generation paths have no empty catch blocks, and any other empty catch is narrow with its variable named `ignored`.
- `GlobalLookupLedgerTest`: the lookup ledger described above.

## Making a change

Before pushing, run `./gradlew check`. It compiles everything with `-Werror`, runs the root build's tests including the NMS modules, the PMD baseline check and the purity allowlists. CI also runs both coverage floor checks and builds each mod loader. Run these too when they apply:

- You changed a signature or class that modded-common uses: `./gradlew verifyFabric26_3`, or the loader build CI runs.
- You moved, renamed or deleted classes: `./gradlew verifyBukkitArtifact`.
- You changed code that runs during chunk generation: run `genProbe` on master and on your branch with the same pack and settings. The signatures must match unless the change is meant to alter worlds.
- You fixed a PMD violation or raised coverage: `./gradlew pmdBaselineShrink` or `coverageFloorRaise`, and commit the result.

To move code that has a baseline, ledger or allowlist row:

1. Move the code and its row in the same commit. Change the row's key to the new type, path or package pair. Keep the value the same or lower.
2. If the move leaves a ledger count lower than recorded, lower it. The gates fail on stale rows too.
3. Run `pmdBaselineShrink` to drop or lower rows the move improved.
4. Code that is new to a file must come out under the PMD limits. A baseline row covers only what was already there.

Tests that reach into the private members of code you move should follow it, through a package-private method rather than reflection.
