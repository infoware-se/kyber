# Security policy

## Reporting a vulnerability

Report a security issue in Kyber privately:

https://github.com/infoware-se/kyber/security/advisories/new

Do not open a public GitHub issue for a security report.

Kyber is a KEEP extension. A design call runs as the authenticated Domino REST user and is limited by that user's access on the target NSF. Every design call also requires the catalog category **KyberEnabled**; a database without it responds **403** **Not Kyber enabled**. Replacing the ACL needs Manager. Creating or deleting a database needs the server privilege **Create databases & templates**. A report should describe how a caller can do more than that user is allowed to do.

This repository is public. Do not commit `.env`, REST passwords, tokens, or host pin files that contain secrets. Include the Kyber version, the API call, and the access level of the user. Do not include passwords, tokens, or a live server name. Do not attach lab logs that contain those values. Public product rules are in [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md).
