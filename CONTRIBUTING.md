# Contributing

Comments, commit messages, and documentation are written in English.

Coding rules live in [CODING_STANDARDS.md](CODING_STANDARDS.md). Public product rules live in [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md). Agent-specific lab rules live in [AGENTS.md](AGENTS.md).

## Development

- JDK 21, Maven 3.9+, and HCL Domino REST API (`DRAPI_HOME`) with the keep-* jars.

```powershell
cd extension
$env:DRAPI_HOME = "C:\Domino\restapi"
.\build.ps1
# optional install onto this machine:
.\build.ps1 -InstallToDrapi
```

**Tests (layered):**

| Layer | Command | When |
| --- | --- | --- |
| Version sync | `.\tools\check-version-sync.ps1` | CI `verify`; before release |
| Hosted POM sync | `.\tools\sync-hosted-pom.ps1` | After a Maven Dependabot bump of `extension/pom.xml` |
| Java format | `.\tools\check-java-format.ps1` | CI `verify`; `-Replace` writes Google Java Format |
| Hosted unit | `.\tools\run-hosted-unit.ps1` | CI `unit-hosted` on every change (JNX + Vert.x Central, KEEP compile stubs, JaCoCo 30% line bar) |
| Jazzer | `.\tools\run-fuzz.ps1` | CI `fuzz` on every change; not a merge gate |
| Dependency-Check | `.\tools\run-dependency-check.ps1` | CI `dependency-check`; hosted Maven graph; fails on CVSS 7+ |
| Unit | `.\tools\run-unit-tests.ps1` | Local full suite with real keep-* jars |
| SpotBugs | `.\tools\run-spotbugs.ps1` | CI `spotbugs` with `-Hosted`; lab host with `DRAPI_HOME` also scans the KEEP build |
| SonarQube Cloud | CI `sonar` | Hosted compile plus JaCoCo report; needs `SONAR_TOKEN` |
| Must-pass smoke | `.\tools\smoke-kyber-api.ps1` | Before merge / after install |
| Lab suite | `.\tools\run-lab-suite.ps1` | Lab host: version sync, Java format, Dependency-Check, full unit, SpotBugs, must-pass smoke |
| Extended smoke | `.\tools\smoke-kyber-api.ps1 -Extended` | Nightly / pre-release (heal probes) |
| Release gate | `.\tools\release-gate.ps1` | Before tag + GitHub Release JAR |
| Publish release | `.\tools\publish-release.ps1` | After the gate: draft, attach assets, then publish |

Unit tests run without a live Domino server. Hosted unit compiles against KEEP stubs because the keep-* jars are not on Maven Central. That hosted suite is the CI unit gate. Hosted output stays in `extension/target-hosted/`. Production `.\build.ps1` runs `mvn clean package` into `extension/target/` and refuses a JAR that contains KEEP stub classes. `keep.version` in `pom.xml` must match the DRAPI keep jars; the build does not rewrite the POM. Hosted Vert.x is pinned to the current 4.5 patch so that Central classpath stays scannable. Production Vert.x, Netty, and KEEP come from DRAPI; the Kyber JAR does not bundle them. The lab host also runs the same tests against the real keep-* jars from `DRAPI_HOME`. Live smoke needs DRAPI and a Kyber-enabled NSF. Smoke refuses `ias.nsf`, `ias_servers.nsf`, `KeepConfig.nsf`, and `names.nsf`. On this lab, pass `-SkipCertificateCheck` to smoke and to the lab suite.

Dependency-Check reads `NVD_API_KEY` from the environment when it is set. Without a key the NVD update is slower and can hit rate limits. `-SkipUpdate` scans the local database after a successful update. Hosted reports stay under `extension/target-hosted/`.

CI SpotBugs compiles against KEEP stubs, so it does not need `DRAPI_HOME`. The lab host still scans the full KEEP build. CERT rules that apply here are in [docs/cert-java-rules.md](docs/cert-java-rules.md).

**Release gate** (`tools/release-gate.ps1`) is Kyber API quality only: version sync, Java format, Dependency-Check, SpotBugs, no untracked `defaults/` resources, a clean `mvn package`, copy `infoware-kyber-<version>.jar`, write the SHA-256 and CycloneDX SBOM, then Extended smoke. A build failure stops the gate. `-SkipSmoke` reports `BUILD-ONLY`. It does **not** call [Aldhani](https://github.com/infoware-se/aldhani) or [Yavin](https://github.com/infoware-se/yavin). Host install and post-deploy “what’s loaded?” smoke belong in Yavin.

```powershell
$env:DRAPI_HOME = "C:\Domino\restapi"
.\tools\release-gate.ps1
# unit + package only when Domino smoke is unavailable:
.\tools\release-gate.ps1 -SkipSmoke
```

**Logging:** Kyber uses `java.util.logging` under `se.infoware.domino.kyber` (see `KyberLog`). INFO covers create/update/delete/import/ensure/compile; WARNING covers soft failures and repairs. Enable FINE on that logger for per-element import detail. Filter Domino/KEEP console on that name.

## Changes on `main`

`main` requires a pull request and green **verify**, **unit-hosted**, **dependency-check**, **spotbugs**, **sonar**, **SonarCloud Code Analysis**, **Analyze (java-kotlin)**, and **Analyze (actions)**. Approving reviews are not required. `enforce_admins` is on, so those rules apply to admin pushes as well.

1. Keep the change focused.
2. Run `.\build.ps1` in `extension` when you can.
3. Keep `extension/pom.xml` version in sync with the version tables in `README.md` and `extension/README.md`, and with `info.version` in `openapi/openapi.kyber.json` (`.\tools\check-version-sync.ps1` / CI `verify`).
4. On a lab host with `DRAPI_HOME`: run `.\tools\release-gate.ps1`, then tag `vX.Y.Z`, write release notes that include the JAR SHA-256, and `.\tools\publish-release.ps1 -Version X.Y.Z -NotesFile <notes.md>`. That script creates a draft, attaches the gate’s `infoware-kyber-X.Y.Z.jar`, `.sha256`, and `.cdx.json`, then publishes. GitHub immutable releases lock the tag and assets after publication. GitHub artifact attestation then signs the published JAR with SLSA provenance and the CycloneDX SBOM.

**CI:** this repository stays public. `verify` runs version sync and Google Java Format on GitHub-hosted Ubuntu. `unit-hosted` runs the Domino-free suite. `dependency-check` scans the hosted Maven graph and uploads the reports. `spotbugs` runs Find Security Bugs on the hosted KEEP-stub compile. `sonar` sends that hosted compile and the JaCoCo report to SonarQube Cloud. SonarQube Cloud then decorates the pull request with the quality gate and any new issues. CodeQL advanced setup scans `java-kotlin` and `actions`, including Dependabot pull requests. `fuzz` runs Jazzer against `DxlXml` and is not a merge gate. OpenSSF Scorecard runs on `main`. GitHub Actions are pinned to commit SHAs. Optional **unit** stays off; a self-hosted Domino runner would expose that host. Smoke is not in Actions. Before merge on a lab host, run `.\tools\run-lab-suite.ps1 -SkipCertificateCheck`. The public product rules are in [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md).

## Related

- MCP adapter: [Aldhani](https://github.com/infoware-se/aldhani) — tools, allowlist, write policy (not design routes)
- Deploy / ops: [Yavin](https://github.com/infoware-se/yavin) — host pins, install, post-deploy smoke (not design routes)
- Coding standards: [CODING_STANDARDS.md](CODING_STANDARDS.md)
- Public product standard: [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md)
- Agent instructions: [AGENTS.md](AGENTS.md)
- Security reports: [SECURITY.md](SECURITY.md)
- Family boundary: [README — Boundary with Aldhani and Yavin](README.md#boundary-with-aldhani-and-yavin)
