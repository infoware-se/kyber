# CERT Java rules that apply to Kyber

Kyber is a KEEP extension. These SEI CERT Oracle Coding Standard for Java rules are the ones that match the current code. The lab host scans the full KEEP build with SpotBugs and Find Security Bugs (`tools/run-spotbugs.ps1`). Hosted CI cannot load the keep-* jars, so that scanner stays off GitHub Actions while the repository is public.

| Rule | Why it applies | How Kyber meets it |
| --- | --- | --- |
| IDS00-J Prevent SQL injection | No JDBC in this extension | Not used |
| IDS01-J Normalize strings before validating them | Design names, NSF paths, and DXL roots are compared after trim and case rules | Existing request validators |
| IDS03-J Do not log unsanitized user input | Design names and NSF paths reach `KyberLog` | `KyberLog` writes one line and replaces CR/LF |
| IDS04-J Safely extract files from ZipInputStream | Kyber does not unpack uploaded archives | Not used |
| IDS07-J Sanitize untrusted data passed to Runtime.exec() | No process launch | Not used |
| IDS10-J Prevent XML external entity attacks | Every design write parses DXL | `DxlXml` enables secure processing, disables external entities, and blocks external DTDs. Designer `DOCTYPE` stays allowed |
| IDS16-J Prevent XML injection | Some DXL is still built as text | Element text and class names are escaped. `$ClassIndexItem` class names must match a Java internal-name charset. About/Using text is escaped before it is written |
| STR02-J Specify locale for case conversion | Design type and hide tokens are case-folded | Call sites that already use `Locale.ROOT` stay that way; remaining `toLowerCase()` sites are review items, not a merge gate |
| ERR00-J Do not suppress checked exceptions | KEEP failures must stay visible | Existing KEEP exception mapping |
| FIO00-J / FIO16-J Canonicalize paths | NSF paths come from the caller | Catalog and ACL checks run on the opened database |
| SER00-J / SER12-J Deserialization | No Java serialization of request bodies | Not used |
| SEC00-J / ENV06-J | No custom class loaders or security-manager grants | KEEP owns the runtime |
| JNI00-J | No JNI in this extension | Not used |

Find Security Bugs maps several of these rules onto bytecode checks. The lab scan fails on XXE, XML injection, path traversal, command/SQL/LDAP/XPath/script injection, Java deserialization, and CRLF log injection.

Regular-expression denial of service on DXL normalize patterns is tracked in [#44](https://github.com/infoware-se/kyber/issues/44). Those patterns are part of the round-trip harness and are not rewritten in the CERT scanner change.
