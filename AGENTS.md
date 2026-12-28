# Agent instructions

Read [CODING_STANDARDS.md](CODING_STANDARDS.md), [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md), [CONTRIBUTING.md](CONTRIBUTING.md), and [SECURITY.md](SECURITY.md) before changing Kyber. The coding standard uses the Infoware headings: Java style, Effective Java, design, secure coding, OWASP, quality gate, and Domino. The public product standard covers license, secrets, hosted CI, supply chain, and release integrity.

## Scope

- This repo is the Kyber KEEP extension and its docs, tests, and smoke tools.
- The repository stays public. CI stays on GitHub-hosted runners. Do not register a self-hosted Domino runner.
- Aldhani is the MCP adapter. Yavin deploys hosts. Do not move those jobs into this repo.
- Leave changes uncommitted unless the user asks to commit, sync, or ship.

## Lab safety

- Install the JAR only under `%DRAPI_HOME%\libs\`.
- Do not PUT design onto live `ias.nsf` or `ias_servers.nsf`.
- Do not print `.env` passwords, REST tokens, or `aldhani.json` secrets.
- When REST or COM hangs, read the Domino logs.
- If the Windows service `HCLDominoServer(CDominoData)` exists, restart that service. Do not start `nserver.exe` by hand.
- Restart REST with `tools/restart-restapi-com.ps1` or `extension/build.ps1 -InstallToDrapi`.
- DXL writes are UTF-8 without BOM.

## Proof

- A DXL or API fix needs a unit test when the behaviour is Domino-free, then live proof on a throwaway NSF.
- Hosted unit is `.\tools\run-hosted-unit.ps1`. Dependency-Check is `.\tools\run-dependency-check.ps1`. Hosted SpotBugs is `.\tools\run-spotbugs.ps1 -Hosted`. The public CI gate is `verify`, `unit-hosted`, `dependency-check`, `spotbugs`, `sonar`, `SonarCloud Code Analysis`, `Analyze (java-kotlin)`, and `Analyze (actions)`. After a Maven Dependabot bump, run `.\tools\sync-hosted-pom.ps1` and commit `extension/pom-hosted-unit.xml`. Hosted unit fails below 30% JaCoCo line coverage. GitHub Actions stay pinned to commit SHAs. Scorecard runs on `main` and is not a merge gate. CI `fuzz` runs Jazzer against `DxlXml` and is not a merge gate. The lab KEEP scan is `.\tools\run-spotbugs.ps1` and needs `DRAPI_HOME`. On a lab host, `.\tools\run-lab-suite.ps1 -SkipCertificateCheck` runs version sync, Java format, Dependency-Check, full unit, SpotBugs, and must-pass smoke.
- Must-pass smoke is `.\tools\smoke-kyber-api.ps1`. Extended smoke adds `-Extended -SkipCertificateCheck` on this lab.
- File remaining confirmed gaps as GitHub issues.
