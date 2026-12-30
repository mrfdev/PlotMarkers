## Maintained release and test servers

- Current release: 2.1.2 build 045, Paper 26.4.1 build 91 BETA,
  `io.papermc.paper:paper-api:26.4.1.build.91-beta`. Exercise the same
  standalone PlotMarkers JAR on #90 (compatibility) and #91 (target).
  Never bundle it with BlueMapAddons or 1MB-Library.
- **Before every new plugin compile**, including a fix, a deliberate recompile
  or a retry after failure, advance `releaseBuild` in `gradle.properties`
  to the next unused number above the highest known attempt, package or
  deployment. Check local and remote history, branches, worktrees, private
  candidates, failed attempts, verification records, archives and installed
  JARs. Preserve zero padding. Never reuse a number, undo a failed reservation
  or rename an old JAR. Testing an existing artifact consumes no number.
  Update current release references before building. Keep old evidence intact.
- Use `./scripts/rebuild.sh` with strict SHA-256 verification. Local attempt
  records under `servers/build-attempts/` survive clean. The local guard
  complements the broader search above. Follow [testing](docs/testing.md)
  and the [upgrade record](docs/releases/2.1.2-build-045-paper-26.4.1-beta.md).
- Prepare fresh macOS fixtures with `python3 -B scripts/fixture.py`.
  Only use `./scripts/start-test-server.sh` or the harnesses against
  disposable copies under ignored `servers/`. Check ports before startup.
  Keep loopback isolation, query/RCON/management off, DiscordSRV inactive
  and exploit protections at safe defaults. Keep licensed material, raw logs,
  player data, server data, backups and JARs private and out of Git.
- Preserve the 26.3 build 035 and 26.4 build 036 fixtures and JARs under
  `servers/archive/`, all earlier rollback material, and the historical
  26.2 tags, evidence and archives. Never start, deploy, publish or push to
  a shared or live destination without separate explicit authorization.
- Begin Paper reviews at <https://docs.papermc.io/llms.txt>, then consult the
  official docs, roadmap, deprecations, defaults and exact-build API/Javadocs.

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
  Run `python3 -B scripts/smoke-test.py --paper-build N --failure-paths` against each
  prepared disposable fixture (N is 90 or 91) to cover Paper integration.
  For local performance comparisons follow [the scale workflow](docs/scale.md).
  For the two-player purchase and rename tests, finish the clean gameplay run
  first. Follow [the compatibility workflow](docs/testing.md#accounts-purchases-and-plugin-mix)
  for both builds. Keep offline codec results separate from authenticated login.
  On each alternate-loader fixture run `--without-multiverse --runs 1 --map-options --display-browser`
  and verify saved markers on both builds with `python3 -B scripts/verify-markers.py --full`.
  The smoke harness's `--java-home` override must
  also select an installed Oracle JDK 27. Follow [testing](docs/testing.md) and
  record actual verification results and remaining manual limitations.

## Agent skills

### Issue tracker

GitHub Issues is disabled for this repository. See `docs/agents/issue-tracker.md`.

### Domain docs

Domain documentation uses the single-context layout: `CONTEXT.md` and `docs/adr/` at the repository root. See `docs/agents/domain.md`.
