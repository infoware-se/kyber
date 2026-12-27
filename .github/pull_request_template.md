## Summary

<!-- What changed and why (English). -->

## Checklist

- [ ] `.\tools\check-java-format.ps1` passes
- [ ] `.\tools\run-hosted-unit.ps1` passes (includes JaCoCo 30% line bar)
- [ ] `.\tools\run-dependency-check.ps1` passes
- [ ] `.\tools\run-spotbugs.ps1 -Hosted` passes
- [ ] CI `sonar` and **SonarCloud Code Analysis** pass on the pull request
- [ ] On a lab host: `.\tools\run-lab-suite.ps1 -SkipCertificateCheck` (version sync, Java format, Dependency-Check, full unit, SpotBugs, must-pass smoke)
- [ ] `extension\build.ps1` passes locally when the change touches Java or the API
- [ ] For a release: `.\tools\release-gate.ps1` (or `-SkipSmoke`) before tag / JAR upload
- [ ] For a release: `extension/pom.xml` version matches `README.md`, `extension/README.md`, and OpenAPI `info.version` (`.\tools\check-version-sync.ps1`)
- [ ] README / extension docs updated when routes or install steps change
- [ ] No tokens, passwords, or `.env` secrets in the diff
- [ ] No Aldhani/Yavin deploy or MCP policy changes in this repo (wrong product)

## Test plan

- [ ] 
