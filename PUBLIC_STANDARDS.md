# Public product standard

Kyber is a public Java product. These rules sit beside the seven headings in [CODING_STANDARDS.md](CODING_STANDARDS.md). Each heading says what applies now, and what is a later goal.

Comments, commit messages, and documentation are English.

## 1. Public source and license

**Now**

- This repository stays public on GitHub.
- The license is [Apache-2.0](LICENSE). Source, docs, and the release JAR use that license.
- The product JAR is published on [GitHub Releases](https://github.com/infoware-se/kyber/releases). The git tree holds source. `tools/build-sample-jar.ps1` builds `tools/samples/Default-Jar.jar` from `tools/samples/Hello.java`. That JAR stays local. The shipped JAR starter is the DXL in `extension/src/main/resources/defaults/jar.dxl`.

**Goal**

- Keep the license notice current in `pom.xml`, the README, and each release.

## 2. Secrets and disclosure

**Now**

- Report a vulnerability privately as described in [SECURITY.md](SECURITY.md).
- Keep `.env`, REST passwords, tokens, host pin files, and live server names out of the tree, issues, pull requests, and lab logs that are attached in public.
- GitHub secret scanning and push protection stay on.
- Local credentials stay in `.env`.

**Goal**

- Keep secret scanning and push protection on for this public repository.

## 3. CI and merge

**Now**

- CI runs on GitHub-hosted runners. A self-hosted Domino runner stays off.
- `main` requires a pull request and green `verify`, `unit-hosted`, `dependency-check`, `spotbugs`, `sonar`, `SonarCloud Code Analysis`, `Analyze (java-kotlin)`, and `Analyze (actions)`. Approving reviews are not required. `enforce_admins` is on.
- The repository default workflow token is read-only. CI sets `contents: read`. GitHub Actions are pinned to commit SHAs.
- Hosted unit, Dependency-Check, and SpotBugs are the public merge tests. The lab host still runs KEEP compile, the KEEP SpotBugs scan, live smoke, and the release gate.
- OpenSSF Scorecard runs on `main` and on a weekly schedule. Scorecard is not a merge gate.
- The project holds the [OpenSSF Best Practices passing badge](https://www.bestpractices.dev/projects/18909).

**Goal**

- Keep the pull-request requirement, the hosted merge checks, and `enforce_admins` on. Approving reviews and `CODEOWNERS` stay off for this repository.

## 4. Supply chain

**Now**

- Maven dependencies are versioned in `extension/pom.xml` and `extension/pom-hosted-unit.xml`.
- CI `dependency-check` scans the hosted Maven graph and fails on CVSS 7 or higher.
- Google Java Format is pinned by version and SHA-256 in `tools/check-java-format.ps1`.
- Dependabot security updates are on. Dependabot version updates cover GitHub Actions and Maven in `extension/pom.xml`. KEEP and JNX stay ignored so those versions follow DRAPI. CI copies shared Maven versions from `pom.xml` into `pom-hosted-unit.xml`. After a Maven bump, commit that hosted POM sync.

**Goal**

- Keep scanner and formatter pins current.

## 5. Tests and analysis

**Now**

- CI `unit-hosted` runs the Domino-free unit suite. That suite is the same unit tests as the lab KEEP build. JaCoCo fails the hosted suite when line coverage is below 30%.
- CI `spotbugs` runs Find Security Bugs on the hosted KEEP-stub compile. CI `sonar` publishes the hosted compile and JaCoCo report to SonarQube Cloud. Sonar coverage exclusions keep `tools/` out of that Java coverage gate. CodeQL advanced setup scans `java-kotlin` and `actions`.
- A confirmed DXL gap gets a fixer, a catalog row, and a unit test.
- Hosted unit fuzzes `DxlXml` parse and serialize, including Designer `DOCTYPE` and external entities.
- CI `fuzz` runs Jazzer against `DxlXml` from `extension/src/fuzz`. That job is not a merge gate.

**Goal**

- Keep the `sonar` merge requirement on.

## 6. Release

**Now**

- A release uses `tools/release-gate.ps1`, a `vX.Y.Z` tag, and `tools/publish-release.ps1`. The script creates a draft, attaches `infoware-kyber-X.Y.Z.jar`, the SHA-256 file, and the CycloneDX SBOM, then publishes.
- GitHub immutable releases are on. The tag and assets stay locked after publication. That setting applies to future releases.
- The release note includes the JAR SHA-256.
- After the release is published, GitHub artifact attestation signs the JAR with SLSA provenance and a CycloneDX SBOM predicate.
- Version numbers stay in sync across `extension/pom.xml`, the READMEs, and OpenAPI.
- Yavin deploys that JAR onto hosts. This repository does not install onto live servers.

**Goal**

- Keep the release attestation workflow and SBOM plugin current.

Reference: [OpenSSF Scorecard](https://scorecard.dev/), [OpenSSF Best Practices](https://www.bestpractices.dev/)
