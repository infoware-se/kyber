# Kyber coding standards

These rules apply to human and AI-written changes in this repository. They follow the Infoware Java Development Standard headings below. Each heading says what applies in Kyber now, and what is a later goal. Public product rules live in [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md).

Comments, commit messages, and documentation are English.

## 1. Google Java Style Guide — how code is written

**Now**

- Kyber Java uses Google Java Format 2.0.0: 2-space indent and a 100-column wrap.
- CI `verify` runs `tools/check-java-format.ps1`. Apply the same layout with `.\tools\check-java-format.ps1 -Replace`.
- Use descriptive names, braces on the same line as the declaration, and explicit imports.
- Keep a change focused. Leave untouched files alone.
- Do not reformat the whole tree unless that reformat is its own change.

**Goal**

- Keep the formatter pin current when Google Java Format releases a new layout.

Reference: [Google Java Style Guide](https://google.github.io/styleguide/javaguide.html)

## 2. Effective Java — how Java is used

**Now**

- Target JDK 21. KEEP and JNX jars stay `provided`.
- Prefer `final` helper classes with a private constructor.
- Use the existing KEEP exception types. Do not swallow a failure that the caller must see.
- Log through `KyberLog` under `se.infoware.domino.kyber`.
- Keep dependencies versioned in `pom.xml`.
- CI `spotbugs` runs SpotBugs 4.10.5.0 with Find Security Bugs 1.14.0 on the hosted KEEP-stub compile (`tools/run-spotbugs.ps1 -Hosted`).

**Goal**

- Keep that scanner pin current. The lab host still scans the full KEEP build.

Reference: *Effective Java*, Joshua Bloch

## 3. Clean Code and SOLID — how code is designed

**Now**

- One change, one concern. A DXL gap gets a focused fixer, not a drive-by rewrite.
- Prefer a small named method over a nested block.
- Reuse the existing import, export, listing, and CRUD paths instead of copying them.
- Leave a public REST shape stable unless the change is the API change.

**Goal**

- Use these ideas as review guidance. They are not numeric merge gates.

## 4. Oracle Secure Coding and CERT — how code stays safe and robust

**Now**

- Validate request input before Domino writes.
- Keep secrets out of source, logs, and GitHub issues. Local credentials stay in `.env`.
- Fail closed on ACL, KyberEnabled, and privilege checks.
- Handle missing notes as the existing 404/400 mapping.
- CERT Java rules that apply to this KEEP extension are listed in [docs/cert-java-rules.md](docs/cert-java-rules.md).
- Design DXL is parsed and serialized through `DxlXml`.
- CI `spotbugs` runs `tools/run-spotbugs.ps1 -Hosted`. On a lab host, `tools/run-spotbugs.ps1` also scans the full KEEP build.

**Goal**

- Keep the CERT scanner pin current.

References: [Oracle Secure Coding Guidelines for Java SE](https://www.oracle.com/java/technologies/javase/seccodeguide.html), [SEI CERT Oracle Coding Standard for Java](https://wiki.sei.cmu.edu/confluence/display/java/SEI+CERT+Oracle+Coding+Standard+for+Java)

## 5. OWASP — how the API is protected

**Now**

- A design call runs as the authenticated Domino REST user and is limited by that user's NSF access.
- Every design call requires catalog category **KyberEnabled**.
- ACL replace needs Manager. Create or delete of a database needs **Create databases & templates**.
- Refuse `$DBIcon` on `/images` and on image-typed helpers. Refuse a WebContent name under `WEB-INF`.
- Must-pass smoke refuses a missing bearer token with **401** and an unmarked NSF with **403** **Not Kyber enabled**.
- Report security issues privately as described in [SECURITY.md](SECURITY.md).
- CI, the lab suite, and the release gate run OWASP Dependency-Check 13.1.0 on the hosted Maven graph in `extension/pom-hosted-unit.xml`. The scan fails on a CVSS score of 7 or higher. `NVD_API_KEY` is optional and only speeds the NVD update.
- The production Kyber JAR does not bundle Vert.x, Netty, or KEEP. Those jars come from DRAPI.

**Goal**

- Keep the Dependency-Check pin current, and rescan when DRAPI ships a new Vert.x or Netty.

Reference: [OWASP](https://owasp.org/)

## 6. Quality gate — how quality is verified

**Now**

- This repository stays public. CI runs on GitHub-hosted runners. A self-hosted Domino runner stays off.
- GitHub Actions are pinned to commit SHAs. The repository default workflow token is read-only.
- CI `verify` checks version sync and Google Java Format. CI `unit-hosted` runs the Domino-free suite with compile-time KEEP stubs. That suite is the same unit tests as the lab KEEP build. JaCoCo fails hosted unit when line coverage is below 30%. CI `dependency-check` scans the hosted Maven graph. CI `spotbugs` runs Find Security Bugs on that stub compile. CI `sonar` sends the hosted compile and JaCoCo report to SonarQube Cloud. CodeQL advanced setup scans `java-kotlin` and `actions`. OpenSSF Scorecard runs on `main`.
- `main` requires a pull request and green `verify`, `unit-hosted`, `dependency-check`, `spotbugs`, `Analyze (java-kotlin)`, and `Analyze (actions)`. Approving reviews are not required. `enforce_admins` is on.
- `DRAPI_HOME` is required for the KEEP compile, the lab KEEP SpotBugs scan, live smoke, and the release gate.
- On a lab host, `tools/run-lab-suite.ps1` runs version sync, Java format, Dependency-Check, full unit tests, SpotBugs, and must-pass smoke. Live behaviour is proved with `tools/smoke-kyber-api.ps1`. Release uses `tools/release-gate.ps1`.
- A confirmed DXL gap gets a fixer, a catalog row in `docs/dxl-roundtrip-fixes.md`, and a unit test.
- Remaining product gaps go to GitHub issues.

**Goal**

- SonarQube Cloud becomes a merge requirement after the `sonar` check is green on `main` ([#52](https://github.com/infoware-se/kyber/issues/52)). Public-product goals are listed in [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md).

## 7. HCL Domino — how code fits the platform

**Now**

- Kyber is a KEEP extension on JNX inside DRAPI. Follow the session and document handling already used in this repo.
- Design in and out is DXL. Honour the Domino 14.5 DTD: page and form `<code>` sits before `<body>`; About and Using have no `<code>` child.
- Sign after a successful write. Compile LotusScript when the note actually carries it.
- Install the built JAR only as `%DRAPI_HOME%\libs\infoware-kyber.jar`. Remove stray copies from the REST root.
- Lab writes stay off live `ias.nsf` and `ias_servers.nsf`.

**Goal**

- Keep Domino rules specific to JNX/KEEP. Legacy Notes `recycle()` advice does not apply to this codebase.
