# Public product standard

Kyber is a public Java product. These rules sit beside the seven headings in [CODING_STANDARDS.md](CODING_STANDARDS.md). Each heading says what applies now, and what is a later goal.

Comments, commit messages, and documentation are English.

## 1. Public source and license

**Now**

- This repository stays public on GitHub.
- The license is [Apache-2.0](LICENSE). Source, docs, and the release JAR use that license.
- The product JAR is published on [GitHub Releases](https://github.com/infoware-se/kyber/releases). The git tree holds source. A small binary test fixture such as `tools/samples/Default-Jar.jar` may stay when a design-import path needs that sample.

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
- `main` requires a pull request and green `verify`, `unit-hosted`, `dependency-check`, `spotbugs`, `Analyze (java-kotlin)`, and `Analyze (actions)`. Approving reviews are not required. `enforce_admins` is on.
- The CI workflow token is `contents: read`.
- Hosted unit, Dependency-Check, and SpotBugs are the public merge tests. The lab host still runs KEEP compile, the KEEP SpotBugs scan, live smoke, and the release gate.

**Goal**

- Pin every GitHub Action to a commit SHA ([#49](https://github.com/infoware-se/kyber/issues/49)).
- Set the repository default workflow token to read-only ([#49](https://github.com/infoware-se/kyber/issues/49)).
- Add OpenSSF Scorecard on GitHub-hosted CI ([#54](https://github.com/infoware-se/kyber/issues/54)).
- Require an approving review and `CODEOWNERS` when Infoware has a second reviewer for this repository ([#55](https://github.com/infoware-se/kyber/issues/55)).

## 4. Supply chain

**Now**

- Maven dependencies are versioned in `extension/pom.xml` and `extension/pom-hosted-unit.xml`.
- CI `dependency-check` scans the hosted Maven graph and fails on CVSS 7 or higher.
- Google Java Format is pinned by version and SHA-256 in `tools/check-java-format.ps1`.
- Dependabot security updates are on. Dependabot version updates currently cover GitHub Actions.

**Goal**

- Add Dependabot version updates for Maven ([#50](https://github.com/infoware-se/kyber/issues/50)).
- Keep scanner and formatter pins current.

## 5. Tests and analysis

**Now**

- CI `unit-hosted` runs the Domino-free unit suite. That suite is the same unit tests as the lab KEEP build.
- CI `spotbugs` runs Find Security Bugs on the hosted KEEP-stub compile. CodeQL scans `java-kotlin` and `actions`.
- A confirmed DXL gap gets a fixer, a catalog row, and a unit test.

**Goal**

- JaCoCo, SonarQube, and a numeric coverage bar become merge requirements after Infoware runs those tools on this repo ([#52](https://github.com/infoware-se/kyber/issues/52)).
- Fuzz `DxlXml` parse and serialize on GitHub-hosted CI ([#53](https://github.com/infoware-se/kyber/issues/53)).

## 6. Release

**Now**

- A release uses `tools/release-gate.ps1`, a `vX.Y.Z` tag, and a GitHub Release with `infoware-kyber-X.Y.Z.jar`.
- Version numbers stay in sync across `extension/pom.xml`, the READMEs, and OpenAPI.
- Yavin deploys that JAR onto hosts. This repository does not install onto live servers.

**Goal**

- Publish the release JAR SHA-256 in the release note ([#51](https://github.com/infoware-se/kyber/issues/51)).
- Attach an SBOM to the GitHub Release ([#51](https://github.com/infoware-se/kyber/issues/51)).
- Sign the release JAR ([#51](https://github.com/infoware-se/kyber/issues/51)).

Reference: [OpenSSF Scorecard](https://scorecard.dev/), [OpenSSF Best Practices](https://www.bestpractices.dev/)
