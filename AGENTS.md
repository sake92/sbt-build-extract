# AGENTS.md

## Architecture

Two sbt subprojects:
- **`core/`** — library (`sbt-build-extract-core`), cross-published for 2.12/2.13/3. Holds the data model case classes with `upickle` JSON serialization.
- **`plugin/`** — sbt plugin (`sbt-build-extract`) for sbt 2 (Scala 3.8.4) and sbt 1 (Scala 2.12.18), via `SbtPlugin`. What differs between them is in `PluginCompat`, in `src/main/scala-3` and `src/main/scala-2.12`. Depends on `core`. The `AutoPlugin` reads sbt settings and writes JSON to `target/build-export/<id>.json`.

Root `build.sbt` sets `ThisBuild / scalaVersion := scala3` (3.8.4); `core` remains cross-published for 2.12.18, 2.13.16, and 3.8.4.

## Development commands

```bash
sbt compile                    # compile all projects
sbt 'plugin / Compile / compile' # compile just the plugin
sbt test                          # unit tests (none currently)
sbt 'plugin / scripted'           # run all scripted integration tests
sbt 'plugin / scripted sbt-build-extract/cross-platform' # run one scripted test
sbt '+plugin / Compile / compile'  # compile the plugin for sbt 1 too
sbt '++2.12.18; plugin / scripted sbt-build-extract/cross-scala' # test the plugin in sbt 1
```

## Scripted tests

Live under `plugin/src/sbt-test/sbt-build-extract/` (because `ScriptedPlugin` is enabled on the plugin subproject — NOT under the root `src/sbt-test/`).

The `test` script file uses sbt's scripted DSL:
- `> taskName` — run an sbt task
- `$ exists <file>` — assert file exists
- `$ exec <shell cmd>` — assert command succeeds (exit 0)
- **Negation:** Use `$ exec sh -c '! ...'` — the `- exec` syntax is NOT supported

## Data model conventions (core)

- Sealed trait enums use the `readwriter[String].bimap` pattern for JSON serialization (see `CrossVersionExport`, `PlatformExport`).
- Case classes use `implicit val rw: ReadWriter[T] = macroRW`.
- `platformOpt` is `Option[PlatformExport]` — serializes as `null`, `"ScalaJS"`, or `"ScalaNative"`.

## Gotchas

### Switching Scala versions: set `crossScalaVersions` too

By default `crossScalaVersions` is just the project's `scalaVersion`, so setting only `scalaVersion` in the session changes it to one version. Plugins like sbt-typelevel choose compiler options by it. All projects are switched together, because each `appendWithSession` reloads the build.

### Inter-project dependencies: use `project.dependencies`, NOT `project.referenced`

`sbt.ProjectDefinition.referenced` calls `dependencies.map(_.project)` which strips the `configuration` field. Use `project.dependencies` to get `ResolvedClasspathDependency` objects that retain `configuration: Option[String]`.

When iterating `project.dependencies`, `dep.project` is a `ProjectRef` (not a String). Use `dep.project.project` to get the project ID string.

### Scala.js and Scala Native settings: no dependency on their plugins

Every exported build would download them, maybe in other versions than it uses. `PlatformSettings` finds their keys by name and reads the values with reflection. If that fails, it logs a warning and exports `null`.

### Compiler options: read them in `Compile / compile` and `Test / compile`

That is what the compiler gets; `projectRef / scalacOptions` misses options set in `Compile`. sbt also adds its own there, with paths of this machine: compiler plugin JARs, SemanticDB and Scala Native source directories. `withoutSbtOptions` in `ConfigurationSettings` removes them. Reading them resolves the dependencies, so there is a fallback to the options of the project.

### The export must not compile the build

It would be slow, and fail for builds that don't compile. Many sbt tasks compile without saying so: `packageOptions` needs `mainClass`, which sbt looks for in the compiled classes. `exportAllBuildStructures` sets it to `None`, and `discoveredMainClasses` to an empty list, so `mainClass` is exported only if the build sets it. In sbt 2, `test / testOptions` needs the compiled tests, so the export reads `Test / testOptions`. The `cross-scala` test has a source file that doesn't compile, to notice this.

### Configurations: settings are inherited

`ConfigurationSettings` exports `Compile`, `Test` and custom configurations in the same way.

A configuration without its own settings gets those of the configuration it extends, or of the project: `Benchmark / sourceDirectories`
are then the ones of `Test`. It exports only custom configurations with source directories of their own, and looks for
`definedTests` in the settings of the project to know if they have their own tests.

### platformOpt: use sbt 2 platform metadata, not `dep.name`

In sbt 2, `ModuleID.platformOpt` and the project `platform` setting identify Scala.js and Scala Native dependencies. The exporter retains the `CrossVersion.prefix`/`suffix` fallback for older metadata:

| Dependency | sbt 2 metadata |
|---|---|
| JVM `%%` | project `platform` is empty |
| ScalaJS `%%` | project `platform` contains `sjs` |
| Scala Native `%%` | project `platform` contains `native` |

Do NOT check `dep.name` — `ModuleID.name` is the bare artifact name and does not contain platform suffixes.

## CI

- **CI** (`.github/workflows/ci.yml`): runs `sbt test` + `sbt 'plugin / scripted'` on push to main and PRs.
- **Snapshots** (`publish-snapshots` job in `ci.yml`): after tests pass on push to main, runs `sbt ci-release`, which publishes a `-SNAPSHOT` version to Central snapshots when the push is not a tag.
- **Release** (`.github/workflows/release.yml`): runs `sbt ci-release` on tag push. Requires Sonatype + PGP secrets (managed by `sbt-ci-release` plugin).
