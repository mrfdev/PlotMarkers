## Maintained release and test server

- Current release: 2.0.4 build 034, Paper 26.3 build 263 STABLE, API coordinate
  `io.papermc.paper:paper-api:26.3.build.263-stable`. Use the STABLE channel for future builds and testing.
- Build with `./scripts/rebuild.sh`: installed Oracle JDK 25 runs Gradle and compiles
  plugin and test sources; installed Oracle JDK 27 runs automated tests and their
  child JVMs. Both source sets target Java 25 bytecode. Reuse build 034 for verification retries.
- Run the ignored `servers/Paper-26.3-stable-034/` instance on JDK 27 using
  `./scripts/start-test-server.sh`. PaperScript uses STABLE and session
  `plotmarkers-paper-26-3-034`; local ports are 28773 (TCP game), 28774 (UDP query,
  disabled), 28775 (TCP RCON, disabled), and 28776 (TCP BlueMap). Check availability
  before startup. Keep DiscordSRV inactive.
- Preserve `servers/Paper-26.2/`, `servers/Paper-26.3/`, `servers/Paper-26.3-stable/`,
  and `servers/jdk-refresh-031/` as rollback material.
- The former shared test server at
  `/Users/floris/MinecraftServer/test-1mb-3.14-mc-26.3/` no longer exists
  (confirmed 2026-10-25). No replacement shared deployment target is designated.
  Do not recreate that path or use historical deployment receipts as a current
  destination. Future shared-server deployments need a user-specified destination;
  the repository-local fixture above remains the maintained test environment.
- Follow [testing](docs/testing.md) and [the upgrade record](docs/releases/2.0.4-build-034-paper-26.3-stable.md).
  Start Paper compatibility reviews at <https://docs.papermc.io/llms.txt>, then
  consult official docs and exact-version Javadocs. Keep exploit protections at
  their safe defaults and keep all server data and JARs out of Git.

## Installed Java toolchains

- `./scripts/rebuild.sh` runs `./gradlew --no-daemon clean build docsCheck`.
  Both entry points use `scripts/java-env.sh` to discover installed JDKs with
  `/usr/libexec/java_home -F -v 25` and `-v 27` on every invocation. Validate the
  actual Java major, `Oracle Corporation` vendor, and `javac` major before building.
  Never pin a patch-version installation folder or silently use another JDK.
- Explicit installed-home overrides are `PLOTMARKERS_BUILD_JAVA_HOME` and
  `PLOTMARKERS_TEST_JAVA_HOME`; `ONE_MB_BUILD_JAVA_HOME` and `ONE_MB_TEST_JAVA_HOME`
  are fallback aliases. Overrides must still pass Oracle 25/27 validation.
- Keep Gradle 9.8.2 or a reviewed compatible version for Java 27 toolchain support.
  The wrapper sets Gradle's Java home explicitly. Every `JavaCompile` task uses
  Oracle 25 with `--release 25`; every `Test` task uses Oracle 27, including its
  worker forks, with Oracle 27 in `JAVA_HOME` and first on `PATH` for child processes.
- Disable JDK automatic discovery and downloads in Gradle; expose only the two
  validated installations. Preserve the wrapper's selection hook when regenerating
  it. Reject protected command-line/JVM-option overrides and stale daemon JVM
  criteria; settings validation must fail if an IDE or other launcher bypasses the
  required selection. No global Java or Gradle configuration changes are needed.
- Run `./gradlew --no-daemon verifyJavaToolchains` to report actual Gradle,
  compiler, and test JVM paths, versions, and vendors. The full rebuild runs four
  toolchain regression tests and verifies Java 25 bytecode for main and test classes.
  Run `python3 scripts/smoke-test.py --failure-paths` separately against the prepared
  disposable fixture to cover Paper integration. Its `--java-home` override must
  also select an installed Oracle JDK 27. Follow [testing](docs/testing.md) and
  record actual verification results and remaining manual limitations.

## Agent skills

### Issue tracker

GitHub Issues is disabled for this repository. See `docs/agents/issue-tracker.md`.

### Domain docs

Domain documentation uses the single-context layout: `CONTEXT.md` and `docs/adr/` at the repository root. See `docs/agents/domain.md`.
