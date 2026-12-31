# Kyber — Infoware REST API for HCL Domino design elements, with a presence- and full-mode-complete export/import DXL round-trip

[![CI](https://github.com/infoware-se/kyber/actions/workflows/ci.yml/badge.svg)](https://github.com/infoware-se/kyber/actions/workflows/ci.yml)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/infoware-se/kyber/badge)](https://scorecard.dev/viewer/?uri=github.com/infoware-se/kyber)
[![OpenSSF Best Practices](https://www.bestpractices.dev/projects/18909/badge)](https://www.bestpractices.dev/projects/18909)
[![Release](https://img.shields.io/github/v/release/infoware-se/kyber)](https://github.com/infoware-se/kyber/releases/latest)
[![License](https://img.shields.io/github/license/infoware-se/kyber)](LICENSE)

Kyber is complete CRUD for the design elements in a Domino NSF. The design you send and store is [DXL](#dxl), the XML Domino Designer already documents. The elements you want to reuse live in [`kyber.nsf`](#templates-in-kybernsf) on the server, and an empty create copies one of them.

Kyber runs as a JAR inside HCL Domino REST API (KEEP / DRAPI). It is an Infoware Solutions Svenska AB product, not an HCL product, and it is published under [Apache-2.0](LICENSE).

| | |
|--|--|
| **Version** | 0.26.47 |
| **API** | `/api/kyber-v1` |
| **JAR** | `infoware-kyber.jar` |
| **Catalog** | OpenAPI version id `kyber` (the Admin UI card) |
| **Swagger tags** | `design-element` for typed CRUD and helpers (`/lookup`, `/fields`, `/columns`, `/summary`, `/diff`, `/schedules`, `/upsert`, `/copy`, …), `design-handler` for `/export`, `/import`, `/database`, `/databases`, `/fromTemplate` |
| **Template NSF** | `kyber.nsf` (`kyber.defaultNsf`) |
| **Category** | `KyberEnabled`. A database without it responds 403 **Not Kyber enabled** |
| **Reference** | [extension/README.md](extension/README.md) |
| **HCL DXL API** | [How 1.1.8 differs from Kyber](docs/hcl-dxl-api-and-kyber.md) |
| **DXL round-trip fixes** | [Catalog + how to add fixes](docs/dxl-roundtrip-fixes.md) |
| **Source** | https://github.com/infoware-se/kyber |
| **MCP** | [Aldhani](https://github.com/infoware-se/aldhani) |
| **Deploy** | [Yavin](https://github.com/infoware-se/yavin) |
| **Contributing** | [CONTRIBUTING.md](CONTRIBUTING.md) |
| **Coding standards** | [CODING_STANDARDS.md](CODING_STANDARDS.md) |
| **Public product** | [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md) |
| **Security** | [SECURITY.md](SECURITY.md) |

## Language

Comments, commit messages, and documentation are written in English. Coding rules are in [CODING_STANDARDS.md](CODING_STANDARDS.md). Public product rules are in [PUBLIC_STANDARDS.md](PUBLIC_STANDARDS.md).

## Kyber enabled

Every call acts only on a database whose catalog category is **KyberEnabled**. In Designer that field is Database properties, on the Design tab, Categories. Setting it on a database that already exists needs **Designer** or higher in that database ACL.

A database without that category responds **403** with the message **Not Kyber enabled**. `GET /databases` leaves it out. An ordinary design route refuses `KeepConfig.nsf`.

`POST /database`, `POST /database/fromTemplate`, and a design import that creates a missing NSF, set the category on the new file. Those calls need the server privilege **Create databases & templates**. A blank field allows everyone. A name in the field may be a user, a server, or a group. Kyber gives the caller Manager on the new file and writes the category in the same step.

`DELETE /database` removes an NSF whose category is **KyberEnabled**. That call needs **Manager** on the file and the server privilege **Create databases & templates**. A database without the category responds **403** **Not Kyber enabled**. `KeepConfig.nsf` cannot be deleted. An ordinary design route refuses `KeepConfig.nsf`.

## Contents

- [Language](#language)
- [Kyber enabled](#kyber-enabled)
- [What you can do](#what-you-can-do)
- [Install](#install)
- [Quick start](#quick-start)
- [Access](#access)
- [Coverage](#coverage)
- [Round trip](#round-trip)
- [HCL DXL API](#hcl-dxl-api)
- [Improvements](#improvements)
- [Security](#security)

## What you can do

### Every design element

Each design element has its own collection. A form is `/forms`, an agent is `/agents`, an XPage is `/xpages`. The same five calls cover views, folders, pages, framesets, shared elements, script libraries, Java, jars, applets, web services, resources, WebContent, themes, composite applications, and XPages project files. The full list is [Coverage](#coverage). Every call names the database with `?nsfPath=`.

| | |
|--|--|
| **List** | `GET /{collection}?nsfPath=` |
| **Create** | `POST /{collection}?nsfPath=&name=` |
| **Get** | `GET /{collection}/{name}?nsfPath=` |
| **Update** | `PUT /{collection}/{name}?nsfPath=` |
| **Delete** | `DELETE /{collection}/{name}?nsfPath=` |

A list returns the names, and an `elements` array with `noteId` and `unid`. `unid` stays when the name changes. `noteId` is local to this NSF and changes when the note is replaced. The array adds `fileName`, `aliases` and `kind` when the note has them. `aliases` is the part of the name after `|`, the name a URL or `OpenForm` uses. A get returns the DXL, with the same `noteId` and `unid`. When several Notes/Web/Mobile copies share a title, `client=` selects the sibling (`notes`, `web`, `mobile`). `hide=` remains an alias. Distinct hide siblings without `client=` are HTTP 409.

The ACL, the application properties, and the database icon are get and put. Domino creates those three with the NSF. A named note with no collection of its own travels in the [round trip](#round-trip) as `designnote`. Documents are application data. A note with no name, such as `$FormulaClass`, is left out of an export.

### DXL

Create, update, and the round trip use Domino DXL. Send it as `text/xml`, or as `application/json` with `dxl` set to that DXL. The design comment is the `comment` attribute in the DXL. A payload without that attribute leaves the comment already on the note.

### Templates in kyber.nsf

`kyber.nsf` is the template library, an ordinary NSF on the server. Design the forms, agents, script libraries, and other elements you want to reuse, and store them there. The file name is `kyber.defaultNsf` in `kyber.properties`, and the default is `kyber.nsf`.

An empty create copies an element of that type from `kyber.nsf` and names it with `?name=`. Optional `?template=` selects which template by case-insensitive name; without it, Kyber uses the first match in case-insensitive name order. Agents, script libraries, and Java sources take `?kind=` so the copy is the right kind. For those three types the empty create is `?kind=&name=` (and optional `?template=`). A `?template=` that is missing from `kyber.nsf` is **400**. When `kyber.nsf` has no element of that type and `template` is omitted, Kyber uses the starter DXL embedded in the JAR (`extension/src/main/resources/defaults`).

Kyber creates `kyber.nsf` on the first design write when the file is missing. The new file has a title, an ACL, and About and Using text that describes the database. It holds no templates until you add them. While that About and Using text is still the text Kyber wrote, those two documents are usage text and are not templates. The database icon is the tile for `kyber.nsf` and is not a template either. Replace an element in `kyber.nsf` and the next empty create uses the replacement.

**JAR starters (dev only).** Runtime never opens `kyber_jar.nsf`. That NSF holds one starter note per top-level `defaults/*.dxl` (not `blank/`, not tied to `kyber_blank.nsf`). Edit there in Designer, then sync into the JAR and rebuild:

```powershell
.\tools\kyber-jar-nsf.ps1 -Seed -Recreate -SkipCertificateCheck   # load JAR starters into kyber_jar.nsf
.\tools\kyber-jar-nsf.ps1 -Sync -SkipCertificateCheck             # write those notes back into defaults/*.dxl
```

**Empty-create reference (dev only, finished baseline).** `kyber_blank.nsf` shows what `POST /database` yields (chrome from `defaults/blank/*_default.dxl`). It is separate from JAR starters:

```powershell
.\tools\kyber-blank-nsf.ps1 -SkipCertificateCheck
.\tools\kyber-blank-nsf.ps1 -Recreate -SkipCertificateCheck
```

## Install

The Domino server stays up. Installing Kyber restarts the `restapi` task only.

### Install a release

1. Download `infoware-kyber-<version>.jar` from the [releases](https://github.com/infoware-se/kyber/releases). The version in the table above is the current one. Check the JAR against the SHA-256 in the release note.
2. Copy it to `%DRAPI_HOME%\libs\infoware-kyber.jar`.
3. In that same folder, remove any older `infoware-kyber*.jar`, and any leftover `keep-design-*.jar` or `iws-design-*.jar`.
4. From the Domino console:

```text
tell restapi quit
load restapi
```

`tell restapi reload` leaves the old JAR loaded. Quit, then load.

### Build and install from source

Building needs JDK 21 and Maven 3.9 or newer. The script reads `keep-core`, `keep-extension`, and `keep-jnx-ext` from `%DRAPI_HOME%`.

```powershell
cd extension
$env:DRAPI_HOME = "C:\Domino\restapi"
.\build.ps1 -InstallToDrapi
```

The script runs a clean package, writes `extension\target\infoware-kyber.jar`, quits restapi, replaces the JAR in `%DRAPI_HOME%\libs\`, and loads restapi. `.\build.ps1` without `-InstallToDrapi` only builds.

## Quick start

Sign in. The token is the `bearer` field:

```powershell
$base = "https://your-domino-server:8880"
$auth = Invoke-RestMethod -Method POST -Uri "$base/api/v1/auth" `
    -ContentType "application/json" `
    -Body '{"username":"user","password":"secret"}'
$headers = @{ Authorization = "Bearer $($auth.bearer)" }
```

List the forms in a database that already exists:

```powershell
Invoke-RestMethod -Method GET `
    -Uri "$base/api/kyber-v1/forms?nsfPath=apps/mydb.nsf" `
    -Headers $headers
```

Create a form from the template in `kyber.nsf`. An empty body copies the template. `name` is the new element's name:

```powershell
Invoke-RestMethod -Method POST `
    -Uri "$base/api/kyber-v1/forms?nsfPath=apps/mydb.nsf&name=Contact" `
    -Headers $headers
```

Send your own design as DXL (`Content-Type: text/xml`). A full form is in the [manual example](extension/README.md#manual-test). A path such as `mail/user.nsf` is one `nsfPath` value. Percent-encode a slash inside an element name: `WEB-INF%2Ffaces-config.xml`.

Per-type create needs an existing NSF. The design import, `PUT /api/kyber-v1/import?nsfPath=&dbTitle=`, creates a missing NSF and imports the design. `POST /database` creates a missing NSF without importing design. `GET /databases` lists the NotesDbDirectory file type this user can open. `fileType` defaults to `database` (1247). `more` is set when other databases of that type exist, and those paths are not returned. The target keeps its own replica id.

A second create of the same name returns **409**. A missing element throws `KeepExceptionNotFound` (OpenAPI **404**). KEEP often maps that exception to HTTP **400**; the message still says it was not found.

## Known limits

These are host/platform boundaries Kyber cannot remove:

| Limit | What clients should do |
|--|--|
| **DXL = Designer DTD** | Round-trip only what `xmlschemas/domino_*.dtd` defines. Gaps that Domino still stores get a targeted fix in [`DxlImportFixes`](docs/dxl-roundtrip-fixes.md) — not a second DXL dialect. |
| **Missing note → HTTP 400** | Kyber raises `KeepExceptionNotFound` (spec **404**). KEEP often maps that exception to **400** with a “not found” message. Treat **404** or **400 + not-found text** as missing. Live smoke accepts both. |

## Access

The call runs as the signed-in user. On a database that already exists, the limit is that NSF's ACL. Listing or reading a design element needs Designer, the same level as creating or changing one.

| ACL on the target NSF | Allowed |
|--|--|
| Designer | List, get, create, update, and delete design |
| Manager | Replace the ACL, including `PUT /upsert?type=acl`, and delete the NSF when its category is KyberEnabled. `-Default-` and `LocalDomainServers` must remain in the new ACL. A Manager includes the Designer rights above. |

The design import (`PUT /import`) into a database that does not exist yet checks the server document privilege **Create databases & templates**. A blank field allows everyone, and a name in the field may be a user, a server, or a group. The import then creates the file, sets the category **KyberEnabled**, and imports the design. `POST /database` and `POST /database/fromTemplate` check that same privilege and create an NSF (empty, or from a template). `DELETE /database` needs Manager on an NSF whose category is KyberEnabled, and the same Create databases & templates privilege. `KeepConfig.nsf` cannot be deleted. The same import into a database that already exists uses the ACL table above. `GET /databases` needs Reader on the database that runs the call. `fileType` defaults to `database` (1247: NSF, NSG, or NSH). `template` (1248) is an NTF. `replica_candidate` (1245) is a database or template that is not disabled for replication. `template_candidate` (1246) is any database or template. A file is returned only when this user can open it. `more` is true when other databases of that type exist, and those paths are not returned.

A Manager may create shared and personal folders, views, and agents. Domino keeps those rights on the Manager level and does not store them as separate checkboxes. Delete documents stays a stored flag at every level. Designer and below need the design checkboxes stored on the ACL entry.

## Coverage

Collections are plural. A get, update, or delete adds `/{name}`.

| Designer | Elements | Collection |
|--|--|--|
| Forms, Views, Folders, Pages, Framesets | one collection each | `/forms` `/views` `/folders` `/pages` `/framesets` |
| Shared Elements | subforms, fields, columns, outlines, navigators | `/subforms` `/sharedfields` `/sharedcolumns` `/outlines` `/navigators` |
| Code | agents, shared actions, script libraries, Java, jars, web service providers and consumers | `/agents` `/sharedactions` `/scriptlibraries` `/javasources` `/jars` `/webservices` `/webserviceconsumers` |
| Code | database script | `/databasescript` |
| Resources | images, files, style sheets, themes, applets, data connections, About, Using | `/images` `/fileresources` `/stylesheets` `/themes` `/applets` `/dataconnections` `/about` `/using` |
| WebContent | files outside `WEB-INF` | `/webcontent` |
| XPages | XPages, custom controls | `/xpages` `/customcontrols` |
| XPages project | `.classpath`, `.project`, `plugin.xml`, `build.properties`, `.settings/`, `WEB-INF/` except `xsp.properties` | `/xpagesresources` |
| WebContent/WEB-INF | `xsp.properties` | `/xspproperties` |
| Composite Applications | wiring properties, applications, components | `/wiringproperties` `/compositeapplications` `/compositecomponents` |
| Application | properties, database icon (`$DBIcon`), ACL | `/applicationproperties` `/dbicon` `/acl` |
| Residual | named notes with no Designer folder | `/designnotes` (bulk folder `_designnotes`) |

Three types take `?kind=` on an empty create:

| Type | `kind` |
|--|--|
| Agent | `lotusscript` `formula` `simpleaction` `java` `importedjava` |
| Script library | `lotusscript` `javascript` `ssjs` `java` |
| Java source | `class` `interface` `enum` |

About, Using, the database script, and Xsp Properties are one note per database: the calls sit on the collection path, with no `/{name}`. Application properties, the database icon, and the ACL are get and put on that same shape. `$DBIcon` is `/dbicon`. A put of that image also updates the workspace icon note, and the launch settings on that note stay. `GET /images` does not list it, and `GET`, `PUT`, or `DELETE /images/$DBIcon` is refused. Image-typed helpers such as `/summary`, `/content`, `/copy`, `/upsert`, and `/import` refuse that name as well. Extra `$DBIcon` clones import and export as `type=dbicon`. A WebContent name under `WEB-INF` is rejected on get, put, and delete. Those notes are `/xpagesresources`, except `xsp.properties`, which is `/xspproperties`.

Bulk `PUT /import` does not run `XPagesProject.ensure`; a non-empty payload is the source of truth for project files, including extra `.classpath` copies. `POST /xpages`, and creating a Java agent, imported-Java agent, Java script library, Java source, or XPage, runs `XPagesProject.ensure`: create-if-absent for missing project notes (`plugin.xml`, `META-INF/MANIFEST.MF` with `Bundle-SymbolicName: kyber_nsf`, `.project`, `Local/plugin/Activator.java`, `.classpath`, `build.properties`, `faces-config`, compiled Activator when importable, `xsp.properties`), then heal/dedupe when Designer pollution is present. The stored `.classpath` lists JRE + plug-in containers only — not Designer's temp `Local/` source folder. Stored `plugin.xml` omits `class=plugin.Activator` (that attribute forces a missing Local build path). The create JSON may include `xpagesProject` with `created`, `skipped`, `failed`, and `repaired` (for example `.classpath` after a Local/ heal). JRE System Library, Plug-in Dependencies, Referenced Libraries, and Data are views Designer builds — not design notes. Jars stored in the NSF are under `/jars`.

The blank-NSF baseline under [`extension/src/main/resources/defaults/blank/`](extension/src/main/resources/defaults/blank/) holds the DXL empty create uses (`($Kyber)` default view, outline, pages, framesets, launch) plus reference ACL/props/icon files and `manifest.json`. A sync uses the baseline so those notes are not treated as application design to remove. They are not the templates in `kyber.nsf`.

Endpoint tables for each collection are in [extension/README.md](extension/README.md).

## Round trip

The design export, `GET /api/kyber-v1/export?nsfPath=`, returns `{ nsfPath, elements: [{ type, name?, noteId?, unid?, dxl, clone? }], skipped }`. Each `skipped` row always has `type` and `message`; `name` when known. That shape is stable for clients. Query `keysOnly=true` returns the type and name inventory without DXL. When the workspace icon note has launch settings, the export carries them as type `launchsettings`. The singleton `$DBIcon` and any extra `$DBIcon` clones are `type=dbicon`. Extra clones set `clone=true` so a later chunked `PUT /import` still keeps them. A lone `type=dbicon` without that flag updates the singleton. The design import is `PUT /import` of that document. Query `compile=false` skips LotusScript compile for that request; chunked clients send it until the last chunk so `compileAll` runs once. The call is not transactional: HTTP stays **200** when KEEP processed the body; `success` is false when `failed` is greater than zero or `compile.errorCount` is greater than zero, and `partial` is true when some notes were written and later elements failed. Earlier writes stay on the NSF. `POST /validate` checks the same document without writing the target NSF: Kyber pre-checks each element, then runs Domino's DXL importer against a throwaway scratch NSF (JNX has no validate-only flag) and deletes that file. The response is `valid`, `errors`, `warnings`, and a truncated `importerLog` when the importer ran. Each error has `index`, `type`, `message`, and a stable `code` (for example `invalid_dxl`, `protected_acl`, `importer_error`, `dry_run_unavailable`). Scratch creation needs **Create databases & templates**. `POST /database` creates a missing NSF without importing design. `PUT /database?dbTitle=` sets the title on an existing NSF without rewriting application-properties DXL. Per-type create needs a database that already exists. On create, `dbTitle` sets the database title. The source `replicaid` is removed, so the target keeps its own. A new NSF receives the embedded Kyber database icon unless the payload already includes one, and a later design refresh is allowed to replace that icon. The ACL is `GET`/`PUT /acl`. GET returns DXL plus structured `entries` and `roles`. Replacing the ACL requires Manager. `-Default-` and `LocalDomainServers` must remain. A payload that omits either of them is **400**, and the ACL is left unchanged.

The DXL DTD that ships with Designer, `xmlschemas/domino_14_5_1.dtd`, is the limit of a round trip. A design detail that the DTD does not define is left unhandled by the exporter and the importer.

**DXL round-trip fixes** live in [`DxlImportFixes`](extension/src/main/java/se/infoware/domino/kyber/dbrequests/design/DxlImportFixes.java) (after every design import / prepare-incoming hooks) and the catalog [`docs/dxl-roundtrip-fixes.md`](docs/dxl-roundtrip-fixes.md) — framesets, subform tablerows, view `$Readers`, unmatched `REM {DNT Begin}`, ACL protect entries, and related in-import cleanups. Live coverage: [`tools/smoke-dxl-roundtrip.ps1`](tools/smoke-dxl-roundtrip.ps1) and full-server NTF regress [`tools/run-bulk-roundtrip-advanced.ps1`](tools/run-bulk-roundtrip-advanced.ps1). Other round-trip limits still follow the Designer DTD; when a new gap appears, add a fix to `DxlImportFixes` and the catalog — do not depend on optional server template NSFs.

[`tools/export-to-repo.ps1`](tools/export-to-repo.ps1) writes that export to disk:

```text
domino/<nsf path>-<replica id>/
  manifest.json
  Forms/  Views/  Code/  Resources/  WebContent/  XPages/  …
```

The folders follow Package Explorer. Each note is `<name>-<note id>.dxl`. `manifest.json` is the import index (`type`, path, name). [`tools/import-from-repo.ps1`](tools/import-from-repo.ps1) reads it. `-OutDir` is a repository root, and the NSF folder is created under `domino/` there. A later export replaces that one NSF folder. These trees stay on disk. This repository does not commit them.

Named notes with no Designer folder are type `designnote`: typed CRUD on `/designnotes`, and the same notes in the bulk export under `_designnotes`.

## HCL DXL API

Domino REST API 1.1.8 adds an experimental DXL API under `/api/dxl`. Kyber does not call it. Kyber stays a KEEP extension under `/api/kyber-v1`. HCL's API is off until `keepconfig.d` enables it, and HCL does not support it for production. It covers 16 classic design types and returns one `<database>` DXL. The differences from Kyber, including access, import, and the icon note, are in [docs/hcl-dxl-api-and-kyber.md](docs/hcl-dxl-api-and-kyber.md).

## Boundary with Aldhani and Yavin

Kyber is one of three Infoware Domino products. The detailed family map lives in [Yavin](https://github.com/infoware-se/yavin); this table is the short form for contributors here.

| | Kyber | Aldhani | Yavin |
|--|--|--|--|
| Role | Design API on DRAPI | MCP server for agents | Deploy / ops |
| Speaks | `/api/kyber-v1` | MCP `POST /mcp` on Domino HTTP | Domino console / Notes COM / file copy |
| Mutates NSF design | Yes (CRUD, export/import, validate, compile, content, inherit, …) | No — only by calling Kyber as `kyberUser` | No |
| NSF gate | Catalog category `KyberEnabled` + Domino ACL | `allowedNsf` (and optional `writeNsf`) before Kyber | Host reachable; no NSF category logic |
| Surface | Full design API | Subset of tools + allowlist + `allowWrite` | Host profiles, version pins, quit/load |
| Policy / refusals | None for capable Manager clients | May refuse database delete, full import, ACL replace | N/A (does not call design APIs) |

**Where new work goes**

| Kind of change | Belongs in |
|--|--|
| Design route, DXL round-trip, blank NSF chrome, JAR element defaults | **Kyber** (this repo) |
| MCP tool, allowlist / `writeNsf`, `allowWrite`, refuse policy, agent UX | **[Aldhani](https://github.com/infoware-se/aldhani)** |
| Host inventory, version pins, promote lab→prod, restart restapi/http, post-deploy “what’s loaded?” smoke | **[Yavin](https://github.com/infoware-se/yavin)** |

Kyber’s pre-release API smoke (`tools/smoke-kyber-api.ps1`) is not Yavin’s post-deploy smoke. See also [Aldhani’s Boundary with Kyber](https://github.com/infoware-se/aldhani#boundary-with-kyber).

## Improvements

Kyber is the design API on DRAPI (Domino JNX). Ship complete design routes here; [Aldhani](https://github.com/infoware-se/aldhani) wraps a subset behind MCP policy, and [Yavin](https://github.com/infoware-se/yavin) deploys which build runs on a host. A local wishlist for **DRAPI and Domino JNX** (API and docs) stays under `ignore/` and is not published with the repo.

**Shipped in 0.26.47**

1. Copy, rename, named write, and import rewrite a Java source public class, interface, or enum to the `.java` file name.
2. `PUT /databasescript` strips `Option Public` and keeps `Option Declare`. Validate and compile fail a database script that still has `Option Public`.

**Shipped in 0.26.46**

1. `POST /copy` and full export accept a live style sheet whose DXL root is `stylesheetresource`. Full export also includes shared columns that typed GET already returns.
2. POST of GET DXL under a new name creates a new design note and leaves the source UNID in place. `/designnotes` lists residual notes only, GET returns residual DXL, and full export keeps unnamed residual notes.
3. Named POST and PUT of web content and XPages resources store FILEOBJECT/`$FileData` bytes that HTTP can read. `POST /database/fromTemplate` uses the create handle. Empty consumer create writes an absolute `https` Initialize endpoint.

**Shipped in 0.26.45**

1. Empty create and named writes now keep the requested identity: folder colors, dataconnection DSN and table, XPages resource bytes, and the consumer Initialize endpoint.
2. `PUT /xspproperties` restores `$FileData` when Domino reports success without applying the payload. A named XPage write rewrites compiled class identity to the new page name.
3. GET `/about` and GET `/using` strip the Designer help URL and leave a deleted note missing. Empty-created web services are signed on the note. A Java agent that uses a Java script library compiles and stamps `$SharedLibraryList`.

**Shipped in 0.26.44**

1. Imported LotusScript keeps Designer layout: methods and declarations stay in their own events, so Designer no longer shows the yellow underline warnings on those notes.
2. A blank database gets readable view and form chrome. The default view is named `($Kyber)` and stays out of the Notes navigator.
3. Empty create rewrites starter identity for names, `$FileNames`, Java classes, images, applets, web services, composite applications, composite components, and wiring properties. Java agents and Java script libraries compile into `%%object%%.jar`. XPage writes keep `$FileNames` and compiled classes.
4. Named GET, PUT, DELETE, and PATCH take `client=` (`notes`, `web`, `mobile`) when several Notes/Web/Mobile copies share a title. `hide=` remains an alias.

**Shipped in 0.26.43**

1. Design import drops `replicaid` with a linear tag scan. Formula text that contains `ReplicaID` stays in the note.
2. Design DXL helpers replace the regexes SonarQube Cloud flagged for backtracking and null dereference.

**Shipped in 0.26.42**

1. Launch-settings and database-properties writes fail when the DXL importer logs an error, the same way design-note import already does.
2. OpenAPI `@MinimumAcl` tests lock every operation to the intended Reader, Designer, or Manager level.
3. Ordinary design routes refuse `KeepConfig.nsf`. Create, import, fromTemplate, and `GET /databases` still open that bootstrap file.

**Shipped in 0.26.41**

1. The release gate stops when the build fails, even if an older JAR is still on disk. Production `build.ps1` runs a clean package, refuses KEEP stub classes, and does not rewrite `keep.version`.
2. Hosted CI writes to `extension/target-hosted/`, so stub classes stay out of the production tree.
3. Smoke deletes the REST auth temp file after login and refuses live NSF paths such as `ias.nsf`.
4. `DELETE /designnotes/{name}` requires the Delete documents ACL, the same check as the other design deletes.

**Shipped in 0.26.40**

1. `DxlXml` parse keeps SAX errors fatal and stays quiet on warnings, so malformed DXL no longer prints parser noise.

**Shipped in 0.26.39**

1. Image-typed helpers refuse `$DBIcon`. The workspace icon stays on `/dbicon`.
2. `POST /copy` opens the target NSF with Designer or higher.
3. Extra `$DBIcon` clones export and import as type `dbicon`. A later `PUT /import` chunk that carries only that clone needs `clone=true`. A lone unmarked `type=dbicon` still updates the singleton.
4. Design DXL is parsed and serialized through `DxlXml`. Secure processing stays on, and Designer `DOCTYPE` stays allowed.
5. DXL normalize, frameset nest, hide fingerprint, and same-title root-tag walks use a linear tag scan.

**Shipped in 0.26.38**

1. `PUT /upsert?type=acl` requires Manager. A Designer can still upsert other design notes.
2. `GET` and `DELETE /webcontent` refuse a name under `WEB-INF`. Those project files stay on `/xpagesresources`.
3. A typed write compiles LotusScript on the written note when the DXL carries it. That covers forms, pages, subforms, views, folders, outlines, shared fields, shared columns, shared actions, and the database script. Framesets stay as they are, because a per-note compile rebuilds `$FrameSet`.
4. `DELETE /database` needs Manager on the NSF and the server privilege Create databases & templates.

**Shipped in 0.26.37**

1. `GET /images` leaves `$DBIcon` out, and `GET`, `PUT`, or `DELETE /images/$DBIcon` is refused. The workspace icon stays on `/dbicon`.
2. `GET /export?keysOnly=true` returns the type and name inventory without DXL. When the workspace icon note has launch settings, the export carries them as type `launchsettings`, and import writes them back.
3. `POST /validate` runs the same LotusScript layout rewrite as import, including script libraries, and reads the importer log only after a dry-run import.
4. About, Using, and navigators join the LotusScript layout walk and `compileAll`. Domino's DTD drops About and Using `<code>`, and navigator LotusScript stays in `$ViewMapDataset`, so compile skips notes whose export has no `<lotusscript>`.
5. The XPages `plugin.xml` starter no longer ends with a trailing NUL.

**Shipped in 0.26.36**

1. A LotusScript class written as its own `<code event>` is stored in `declarations` on shared fields and shared actions. When incoming DXL lists user Functions and then user Subs, those Subs are stored first. Shared field `onchange` stays in place. A class inside a shared action is stored in that action's `declarations`.
2. Sub/Function reorder stays inside one action or among note-level events, so action-bar `click` stays on the action.

**Shipped in 0.26.35**

1. A LotusScript class written as its own `<code event>` is stored in `declarations` on views and folders. When incoming DXL lists user Functions and then user Subs, those Subs are stored first. Built-in view events such as `queryopendocument` stay in place.
2. `POST /compile` names a missing `Use` / `UseLSX` module on a LotusScript web service provider. Provider `Use` lines are read from decoded `$AssistAction` source.

**Shipped in 0.26.34**

1. A LotusScript class written as its own `<code event>` is stored in `declarations` on script libraries, agents, forms, pages, subforms, and database script.
2. When incoming DXL lists user Functions and then user Subs, those Subs are stored first. Interleaved Designer-saved notes stay as written. Built-in events such as form `queryopen` stay in place.
3. `POST /compile` still fails a missing `Use` / `UseLSX` module, and the error row names the module.

**Shipped in 0.26.33**

1. LotusScript web service consumers and providers compile after create/update/import and in `POST /compile` as `webserviceconsumer` / `webservice`. Java web services stay uncompiled. `compileAll` retries script libraries after consumers and providers. ROUND_TRIP strips provider `$AssistVersion`.
2. `/scriptlibraries/{name}` returns 404 for a consumer. Creating or importing a script library under a live consumer name, or a consumer under a live script library name, fails instead of rewriting the note. `/lookup` and `/summary` report consumers as `webserviceconsumer` and providers as `webservice`.
3. A `PUT /import` batch that writes no DXL skips `compileAll` and `DxlImporter.getResultLog`, so a refused cross-kind import no longer panics nrestapi.

**Shipped in 0.26.32**

1. ACL DXL round-trip writes through JNX `Acl`, including `maxinternetaccess` and ACL-wide flags such as `adminservermaymodify`. ROUND_TRIP sorts `aclentry` names so protected `LocalDomainServers` order does not fail compare.
2. Nested frameset identity survives import: quoted-attr-safe tag parse, last DXL REPLACE after nest/size restore, and `compileAll` skips framesets without LotusScript so `$FrameSet` is not flattened.
3. Hide-sibling named CRUD for form, page, frameset, view, folder, subform, agent, outline, navigator, script library, shared field, shared column, and image. Query `client=` selects the sibling. `hide=` remains an alias. Same-title copies that share one hide resolve to one note. Distinct hide siblings without `client=` are HTTP 409.
4. Import delete with a DXL UNID or `hide=` removes that one sibling. A name-only import delete still drains same-title notes. A delete-only `PUT /import` skips `compileAll` and `DxlImporter.getResultLog`.

**Shipped in 0.26.31**

1. Same-title design copies survive import: `HideClient` / `HideVariantFix` keep Notes/Web/Mobile image siblings, and `SameTitleDupFix` keeps distinct same-title DXL (including extra `$DBIcon`, Shared Actions `$ACTIONS`, and XPages project files). Extra `$DBIcon` clones are renamed off the live singleton for REPLACE, then renamed back.
2. Clone REPLACE restores `$LANGUAGE`, missing DXL items, image/file bytes, datetime `dst`, and live identity without rewriting `onrefresh` as `refresh`. ROUND_TRIP unwraps `<run readingorder>` when that is the only attribute; `KNOWN_DOMINO_LOSS` lists `readingorder`.
3. Lab full corpus **111** NSF: `importFailed=0`, `missingAbsent=0`, `dxl_changed=0`, `assertFail=0`, `missingDup=0`. Frameset size assert matches title+`hide=`. SkipCompleted requires `kyberVersion` and installed JAR SHA256. `lab/missingdup-baseline` is in the repo.

**Shipped in 0.26.30**

1. Crash-safe chunked `PUT /import`: query `compile=false` until the last chunk so `compileAll` runs once; `compileAll` failures stay in the import response instead of dropping nserver. Bulk runner defaults to serial NSF jobs, rejects stale OutJson, and aborts when REST dies.
2. Frameset hide-variant repair resolves the live note by UNID, then title+`hide=`. Hide-variant finalize runs the same sign + re-REPLACE path. JNX size walk is skipped when the layout tree does not match the DXL nest, so Notes/Web siblings keep their own nested `columns`/`rows`.
3. Lab `missingDup` seed: bulk uses `lab/missingdup-baseline` when `-MissingDupBaselineDir` is omitted.

**Shipped in 0.26.29**

1. `OpenApiContractTest` — OpenAPI ops extend `KyberRequest` (allowlist: templates, preview, category); `text/xml` writes use `AbstractImportDxlHandler`.
2. `PUT /import` reports `partial: true` when some notes were written and later elements failed; HTTP stays 200; docs/OpenAPI say the write is not transactional.

**Shipped in 0.26.28**

1. `DxlImportFixes.prepareIncoming` — single pre-import path for form/page/subform/frameset/view/folder; hide-variant finalize uses the same entry.
2. Catalog ids locked to `docs/dxl-roundtrip-fixes.md`; docs drift (designnote CRUD, `importerLog`, ACL `/entries`/`/roles`).
3. Bulk runner forwards `-MissingDupBaselineJson` / `-MissingDupBaselineDir`.

**Shipped in 0.26.27**

1. Normalize-parity corpus 6→15 fixtures + `FIXTURES.txt`; `DesignDiffPsParityTest` via MethodSource.
2. Smoke `missingDup` policy — presence/full auto-baseline previous `-OutJson` + warn; `-FailOnMissingDup` opt-in; `-SkipMissingDupBaseline`; bulk forwards switches.

**Shipped in 0.26.26**

1. `OpenApiMinimumAclTest` — every OpenAPI `operationId` maps to a `@MinimumAcl` dbrequest (215).
2. `DesignDiffPsParityTest` — Java↔PowerShell `Normalize-Dxl` parity on fixture corpus; `tools/normalize-dxl-file.ps1`.
3. `ViewDxlFix` logs `missingRoles=[…]` when stripping `$Readers`; catalog id `view_readers`.
4. `DesignDiff.KNOWN_DOMINO_LOSS` + docs (ROUND_TRIP vs volatile `/diff`); `hide_client_variant` types synced to `HideVariantFix`.
5. Smoke `-FailOnMissingDup` / `-MissingDupBaselineJson` for same-title collapse regressions.

**Shipped in 0.26.25**

1. `ViewDxlFix` — strip `$Readers` only when a bracketed ACL role is missing on the target (keep readers after ACL import).
2. `DesignAccess.readCreateAccess` — `IllegalStateException` falls back to KEEP (no fail-open “everyone”).
3. Smoke round-trip JSON records `kyberVersion` from `pom.xml`.
4. Hosted CI `unit-hosted` — DXL fix unit tests via `pom-hosted-unit.xml` (JNX from Maven Central, no KEEP JARs).

**Shipped in 0.26.24**

1. Narrow `ExactTitleDedupFix` — drop only empty shells; keep non-empty / `$LANGUAGE` siblings; import reports `deduped[]`.
2. Split normalize: public `/diff` uses volatile-only; round-trip harness keeps aggressive `normalizeForDiff` / `Normalize-Dxl` (volatile items, fitmargins/region, datetimeformat, conflictaction, web onClick, …).
3. HideVariant staging delete no longer scans ALLNONDATA via `BulkOnlyNotes.find` + `allItems` (teamrm145 HTTP 408 / restapi PANIC); typed `deleteNamed` path + title-first find.
4. Smoke progress log (`-ProgressLog`); **teamrm145** full green (`2961` identical).

**Shipped in 0.26.23**

1. `ExactTitleDedupFix` — Domino same-title UPSERT collapse for all named types; keep the richest sibling, leave distinct `hide=` variants for `HideVariantFix`.
2. Full-mode normalize expansion (Java + `Normalize-Dxl`): LotusScript case/`:`/pipes/comments, font `familyid`/`pitch`, `$FormulaClass`/`$Form_RepId`, table/`doclink`/`sectiontitle` chrome, orphan `<border/>`, opaque `javaresource` (+ empty strip), keywords default `columns='1'`, designer blue `#0066b3`→`#0060a0`, and related RT rewrite noise.
3. **`CompareMode=full` complete** on the residual 27 NSF (`dxl_changed=0`); presence KPI still `importFailed=0` / `missingAbsent=0`.

**Shipped in 0.26.22**

1. Fix `REM {DNT Begin/End};` normalize — no longer eats the rest of single-line DXL after whitespace collapse (was false `dxl_changed` on certstore/admin chrome).
2. More full-mode strip: view default chrome, `actionbuttonstyle bgcolor='system'`, `hide='v3 v4strict'`, pale-cyan `#d0fff7`→`#e0ffff`, empty `lotusscript`/`popuptext`, `sectiontitle pardef=` remap.
3. Corpus `CompareMode=full`: **84/111** green (was 63); 27 NSF still have residual `dxl_changed` (closed in 0.26.23).

**Shipped in 0.26.21**

1. `DxlExportOptions` — shared exporter flags (no doctype/xmldecl; omit signer/compile items) on all design exports.
2. Full-mode normalize (Swiper/CompareDBs-informed + RT noise): `leftmargin='0'`, empty web `javascript`, soft-identity `alias` strip, consecutive empty `compositedata/`, non-roundtrippable web Java-in-`javascript`.
3. Stickprov dircat5 / admin4 / mailbox green on `CompareMode=full` (`dxl_changed=0`).

**Shipped in 0.26.20**

1. `HideVariantFix` — same title with different Notes/Web/Mobile hide flags survives bulk import (`copyToDatabase` + UNID `REPLACE`); dircat5 hide pairs `missingDup=0`.
2. Alias+Hide multi-fix — do not reintroduce a dropped alias as `alias=name`, and do not restore a shared alias onto the hide clone.
3. `CompareMode=full` — shared `Normalize-Dxl` / `DesignDiff` normalization; hard-fail on `dxl_changed` (ACL/frameset DXL identity skipped).
4. Install JAR only under `%DRAPI_HOME%\libs\` (purge stray copies in the REST root).

**Shipped in 0.26.19**

1. Frameset orientation from DXL `columns`/`rows` + re-UPSERT after sign; smoke matches any source size variant for duplicate frameset titles — former assert NSF set green on lab retest.

**Shipped in 0.26.18**

1. Frameset size repair runs again **after** sign (Domino/JNX often rebuilds `$FrameSet` on sign).
2. Executable fix catalogs: `PREPARE_INCOMING_FIXES` + `BATCH_PREP_FIXES` alongside `REGISTERED_FIXES`.
3. Presence/import smoke align with the release bar — frameset size assert is reported, not a hard fail. `CompareMode=full` uses normalized DXL identity (`Normalize-Dxl` / `DesignDiff`) and hard-fails on `dxl_changed`.

**Shipped in 0.26.17**

1. Paren soft-name: stage only distinct `(Name)`↔`Name` pairs — not exact duplicate titles (`$fmMiniSwitcher`×2); avoids CREATE/import crashes on dircat5.
2. `PictureDxlFix` — strip illegal `hidewhen` code children from `picture`/`button` (Domino 6942).
3. **Presence round-trip complete** on the default corpus (**111** NSF deep re-run: Domino NTF copies + IAS + OpenNTF ext + seed) — `importFailed=0`, `missingAbsent=0`. See `docs/dxl-roundtrip-fixes.md`.

**Shipped in 0.26.16**

1. Paren soft-name fix — Domino collapses `view`/`folder`/`form`/`subform` titles `(Name)`↔`Name`; stage + in-place `$TITLE` rename (decsadm / dominodla / mail145 paren notes).
2. File-resource soft-name fix — same underscore/case soft identity as images (`dijit/_Calendar.js` vs `dijit/Calendar.js`).
3. Skip replication-formula notes with empty `$ReplFormula` text (`ias_servers` `CN=…` residual).

**Shipped in 0.26.15**

1. `GET /export?keysOnly=true` — type/name inventory without DXL (fast presence second pass).

**Shipped in 0.26.14**

1. Alias collision fix for presence RT — split all `\|` alias tokens and honor NSF-claimed tokens across chunked `PUT /import` (mail145 paren forms / `CalendarFS`).
2. Image soft-name fix — Domino collapses image titles that match ignoring case/underscores; stage + in-place `$TITLE` rename so both survive (`V14Folder_Grey.png`).

**Shipped in 0.26.13**

1. Structured ACL entry and role CRUD — `GET|PUT|DELETE /acl/entries[/{name}]` and `/acl/roles[/{name}]` (JSON; Manager for writes). Keeps bulk `PUT /acl` DXL. Refuses deleting `-Default-` / `LocalDomainServers`; refuses deleting a role still assigned to an entry.

**Shipped in 0.26.12**

1. `PUT /upsert` — one-element create-or-replace from DXL on an existing NSF (preserves UNID on replace; no bulk import / no `compileAll`).

**Shipped in 0.26.11**

1. `GET /schedules` — NSF-wide agent trigger/schedule inventory (`trigger=`, `scheduledOnly=` filters); no full DXL.

**Shipped in 0.26.10**

1. `GET|POST /diff` — compare two live notes (`type`/`name`/`toName`) or a note to proposed DXL; structured field/column/comment ops plus DXL line hunks (volatile attrs stripped).

**Shipped in 0.26.9**

1. `GET /summary?type=&name=` (or `unid` / `noteId`) — aliases, kind, comment, agent trigger/schedule, field/column counts, view forms; DXL omitted unless `includeDxl=true`.

**Shipped in 0.26.8**

1. `GET /fields?type=form|subform&name=` — field name/type/kind inventory without full DXL.
2. `GET /columns?type=view|folder&name=` — column title/formula/flags inventory without full DXL.

**Shipped in 0.26.7**

1. Family boundary docs: Kyber | Aldhani | Yavin (where new work goes; smoke vs post-deploy).
2. `tools/check-version-sync.ps1` + `tools/release-gate.ps1` (unit/package + Extended API smoke; Kyber-only).
3. CI optional self-hosted `unit` when `KYBER_SELF_HOSTED_UNIT=true`.

**Shipped in 0.26.6**

1. CI `verify` checks pom version against root README, extension README, and OpenAPI `info.version`.
2. README **Known limits** (Designer DTD round-trip; KEEP maps missing notes to HTTP 400); OpenAPI `404NotFound` spells out the KEEP mapping.

**Shipped in 0.26.5**

1. Track `defaults/xpages-project/activator-java.dxl` so clean clones and release JARs include the `Local/plugin/Activator.java` starter.

**Shipped in 0.26.4**

1. Docs and OpenAPI document `XPagesProject.ensure` (heal/dedupe, no Local/`Activator` class) and create-response `xpagesProject` (`created` / `skipped` / `failed` / `repaired`).
2. Extension README: Logging (`KyberLog`) and Extended smoke heal probe.

**Shipped in 0.26.3**

1. XPages skeleton `.classpath` omits Designer’s temp `Local/` source folder; `plugin.xml` omits `class=plugin.Activator` (avoids missing Local build-path errors).
2. `XPagesProject.ensure` dedupes and heals polluted `.classpath` / `plugin.xml`; create responses include `xpagesProject.repaired`.
3. Shared `KyberLog` (JUL under `se.infoware.domino.kyber`) for create/update/delete/import/ensure/compile.
4. Test layers: `tools/run-unit-tests.ps1`, must-pass smoke, `-Extended` heal probe.

**Shipped in 0.26.2**

1. Blank empty-create chrome uses `defaults/blank/*_default.dxl` (`($Kyber)` view, 56px title row, titled **Kyber Blank**).
2. Domino’s empty-`$TITLE` view stub is removed after create so Designer does not show a duplicate untitled view.
3. `kyber_jar.nsf` is starters-only (no blank chrome); `-Seed`/`-Sync` rewrite top-level `defaults/*.dxl` for JAR defaults.
4. `xpagesresource` starter is a valid empty `local/…` note (importable); Eclipse `.project` stays under `xpages-project/`.

**Shipped in 0.26.1**

1. Missing design notes return **404** (`KeepExceptionNotFound`); failed post-write lookup is a server error.
2. `PUT /acl` refuses dropping `-Default-` / `LocalDomainServers` before template ACL inject.
3. Empty `PUT /import` on an existing NSF skips DxlImporter/`compileAll` (avoids nrestapi LockMemHandle panics on this host).
4. `/content` reads Designer `<png>`/`<gif>` bodies; agent kind detects `agenttype=formula|simpleaction`.
5. Blank NSF web launch opens `$MainFrameset`; restart/smoke wait for a stable restapi window after reload.

**Shipped in 0.26.0**

1. Lookup and search — `GET /lookup?unid=`|`noteId=`, `GET /search?q=`, agent list `trigger` metadata.
2. Copy, rename, patch — `POST /copy`, `POST /rename`, `PATCH /patch` (`comment` / `alias`).
3. Binary resources — `GET|PUT /content?type=image|fileresource|jar|dbicon` with `contentBase64`.
4. Compile and category — `POST /compile`, `PUT /database/category?enabled=`, import response `compile` + truncated `importerLog`.
5. Templates — `GET /templates?type=`, `POST /defaults/preview` (empty create `?template=` already existed).
6. `designnote` CRUD — `/designnotes` collection.
7. From template / inherit — `POST /database/fromTemplate`, `POST /database/inherit` (`Database.refreshDesign`).

Also shipped earlier. Bulk DXL round-trip + typed CRUD (applet/dataconnection, alias-collision fix) in **0.25.0**. `PUT /database?dbTitle=`, structured `GET /acl`. Special Domino titles: **`/named/{type}?name=`**. ACL **replace** and database **delete** stay privileged Manager operations; MCP products may refuse them.

**Next (high value for agents / Aldhani)**

Agent helpers through **Upsert** (0.26.12) and structured **ACL entry/role CRUD** (0.26.13) are shipped. **Presence** DXL round-trip is complete on the default corpus (0.26.17). Lab **full** round-trip on the same 111 NSF corpus is `importFailed=0`, `missingAbsent=0`, `dxl_changed=0`, `assertFail=0`, `missingDup=0` (2026-12-20). Medium backlog for Kyber design routes is empty. Lab presence JSON for the 111-NSF corpus is seeded under `lab/missingdup-baseline` for `missingDup` regression checks. Remaining open gap: [#43](https://github.com/infoware-se/kyber/issues/43) waits on an HCL Domino REST API upgrade that ships patched Vert.x and Netty. The Kyber JAR does not bundle those runtime jars. Aldhani MCP policy and Yavin multi-host deploy stay outside this repo.

Out of scope for Kyber. Application documents, DQL, running agents as a general automation API, server console, directory user/group admin (outside the NSF ACL), Aldhani MCP policy, and Yavin host deploy / post-deploy smoke.


## Security

A design call runs as the authenticated REST user and stops at that user's ACL on the target NSF. Report a vulnerability in private, not in a public issue: [open a security advisory](https://github.com/infoware-se/kyber/security/advisories/new). The policy is [SECURITY.md](SECURITY.md).

## License

Kyber is open-source software licensed under the Apache License, Version 2.0. Copyright 2026 Infoware Solutions Svenska AB.

[Apache-2.0](LICENSE).
