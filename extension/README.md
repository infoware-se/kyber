# Kyber — Infoware REST API for design elements (`infoware-kyber.jar`)

Not an HCL product. Runs as a KEEP/DRAPI extension.

| | |
|--|--|
| **Version** | 0.26.47 |
| **API** | `/api/kyber-v1` |
| **Catalog id** | `kyber` (Admin UI / OpenAPI version key) |
| **Spec** | `openapi/openapi.kyber.json` |
| **Category** | `KyberEnabled`. A database without it responds 403 **Not Kyber enabled** |

Kyber is complete CRUD for the design elements in an NSF. The target database is the query param **`nsfPath`**.

GET restores `wassignedby` when Domino DXL export omits the live note signature. The body of a create, an update, and a round trip is Domino DXL. Send `text/xml`, or `application/json` with `dxl` set to that DXL. The design comment is the `comment` attribute in the DXL. A `$Comment` item is stored when the DXL has no comment attribute. A payload with neither leaves the comment already on the note. View DXL that omits colors gets a white background and a visible header row. An image write keeps `$MimeType` from the bytes or the file name, and GET keeps `imagename`. A column write keeps a value formula that matches the column `itemname`. The grammar is the DTD shipped with Designer, `xmlschemas/domino_*.dtd`. The stored design is the DXL.

`kyber.nsf` is the site template library. The property `kyber.defaultNsf` names it and defaults to `kyber.nsf`. Put the design elements you want to reuse in that database. An empty create copies a match by name, with optional `?template=` to pick which one and `?kind=` for an agent, a script library, or a Java source. Without `?template=`, Kyber uses the first match by case-insensitive name. A missing `?template=` is **400**. When the template database has no such element and `template` is omitted, Kyber uses the starter DXL in the JAR (`resources/defaults`). Kyber creates `kyber.nsf` on the first design write if the file is missing. The new file explains itself in About and Using and holds no templates until you add them. Those two documents, and the database icon, are not templates.

JAR starters are developed in a local `kyber_jar.nsf` only — that NSF is not part of runtime resolution. Use [`tools/kyber-jar-nsf.ps1`](../tools/kyber-jar-nsf.ps1) `-Sync` when you intentionally want to update the embedded `defaults/` DXL; `-Seed` only to (re)load JAR files into the NSF. Inspect a Kyber empty create with [`tools/kyber-blank-nsf.ps1`](../tools/kyber-blank-nsf.ps1) (`kyber_blank.nsf` via `POST /database`).

Standard collection CRUD:

| | Path | operationId |
|--|------|-------------|
| **List** | `GET /agents` | `listAgents` |
| **Create** | `POST /agents?name=` (empty → default; **409** if exists) | `createAgent` |
| **Get** | `GET /agents/{name}` | `getAgent` |
| **Update** | `PUT /agents/{name}` (**404** if missing) | `updateAgent` |
| **Delete** | `DELETE /agents/{name}` | `deleteAgent` |
| **Special names** | `GET\|PUT\|DELETE /named/{type}?name=` (e.g. type `subform`, name `(SignatureOption)`) | `getNamed` / `updateNamed` / `deleteNamed` |

Same pattern for other named types (`/forms`, `/scriptlibraries`, `/xpagesresources`, …). Write responses include exported `dxl`. Use `/named/{type}?name=` when the Domino title has parentheses or other characters that Vert.x rejects **raw** in a path segment (encode `%28`/`%29` also works on `/…/{name}`). When several Notes/Web/Mobile copies share a title, pass `client=` (`notes`, `web`, `mobile`). `hide=` remains an alias. Distinct hide siblings without `client=` are HTTP 409.

A list keeps the name array and adds `elements`: `name`, `noteId`, and `unid`, plus `fileName`, `aliases` and `kind` when the note has them. `unid` stays when the name changes. `kind` is filled for agents, script libraries and Java sources. `aliases` is the part of the name after `|`, the name used by a URL or `OpenForm`.

## Supported types

| Type | List | Create | Update | Get | Delete |
|------|------|--------|--------|-----|--------|
| Named (form, view, page, …) | `GET /{types}` | `POST /{types}?name=` | `PUT /{types}/{name}` | `GET /{types}/{name}` | `DELETE /{types}/{name}` |
| About / Using / Database Script | — | `POST /about` etc. | `PUT /about` etc. | `GET` | `DELETE` |
| Xsp Properties | — | `POST /xspproperties` | `PUT /xspproperties` | `GET` | `DELETE` |
| DB icon (`$DBIcon`) | — | — | `PUT /dbicon` | `GET /dbicon` | — |
| Application Properties / ACL | — | — | `PUT` | `GET` | ACL bulk: —; ACL entry/role: `DELETE /acl/entries\|roles/{name}` / App props: — |

`$DBIcon` is excluded from `GET /images` — use `/dbicon`. Kinded types (`agent`, `scriptlibrary`, `javasource`) take `?kind=` + `?name=` on empty-body `POST`.

OpenAPI operationIds: `listX` / `getX` / `createX` / `updateX` / `deleteX`.

All paths are under `/api/kyber-v1` and require `?nsfPath=`.

## Kyber enabled

Every call acts only on a database whose catalog category is **KyberEnabled**. In Designer that field is Database properties, on the Design tab, Categories. Setting it on a database that already exists needs **Designer** or higher in that database ACL.

A database without that category responds **403** with the message **Not Kyber enabled**. `GET /databases` leaves it out. An ordinary design route refuses `KeepConfig.nsf`.

`POST /database`, `POST /database/fromTemplate`, and a design import that creates a missing NSF, set the category on the new file. Those calls need the server privilege **Create databases & templates**. A blank field allows everyone. A name in the field may be a user, a server, or a group. Kyber gives the caller Manager on the new file and writes the category in the same step.

`DELETE /database` removes an NSF whose category is **KyberEnabled**. That call needs **Manager** on the file and the server privilege **Create databases & templates**. A database without the category responds **403** **Not Kyber enabled**. `KeepConfig.nsf` cannot be deleted.

## Design export, import, and database (`design-handler`)

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/export?nsfPath=` | Design export of a database that already exists. `skipped` rows always have `type` and `message`; `name` when known. `keysOnly=true` returns type and name without DXL. Workspace launch settings export as type `launchsettings` |
| PUT | `/import?nsfPath=&dbTitle=&compile=` | Design import. When the file is missing, checks Create databases & templates and creates the NSF. `compile=false` skips LotusScript compile for that request (chunked import uses it until the last chunk). Response may include `compile` and a truncated `importerLog` |
| POST | `/validate?nsfPath=` | Dry-run of `PUT /import`. Pre-checks plus Domino importer against a scratch NSF (target unchanged). Response: `valid`, `errors`, `warnings`, truncated `importerLog`. Scratch needs Create databases & templates. The NSF must already exist |
| POST | `/database?nsfPath=&dbTitle=` | Create database. Checks Create databases & templates and sets the category KyberEnabled. 409 if the file exists |
| POST | `/database/fromTemplate?nsfPath=&templateNsfPath=&dbTitle=` | Create NSF from an NTF/NSF template. Same Create databases & templates check; sets KyberEnabled. 409 if the file exists |
| PUT | `/database?nsfPath=&dbTitle=` | Set database title on an existing Kyber-enabled NSF without rewriting application-properties DXL |
| PUT | `/database/category?nsfPath=&enabled=` | Set or clear the catalog category KyberEnabled |
| DELETE | `/database?nsfPath=` | Delete database. Needs Manager, Create databases & templates, and the category KyberEnabled. KeepConfig.nsf cannot be deleted |
| GET | `/databases?fileType=` | List databases this user can open whose category is KyberEnabled. `fileType` is `database` (1247, default), `template` (1248), `replica_candidate` (1245), or `template_candidate` (1246). `more` is set when other databases of that type exist |

## Design helpers (`design-element`)

Cross-cutting routes in addition to per-type CRUD. A missing design note throws `KeepExceptionNotFound` (OpenAPI **404**; KEEP often maps that exception to HTTP **400** with a “not found” message).

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/lookup?nsfPath=&unid=` or `noteId=` | Resolve one design note by UNID or noteId (`includeDxl` optional) |
| GET | `/search?nsfPath=&q=` | Search by name and/or DXL substring (`types`, `match`, `limit` optional) |
| GET | `/fields?nsfPath=&type=form\|subform&name=` | Field name/type/kind inventory without full DXL |
| GET | `/columns?nsfPath=&type=view\|folder&name=` | Column title/formula/flags inventory without full DXL |
| GET | `/summary?nsfPath=&type=&name=` or `unid=`/`noteId=` | Compact inventory (aliases, trigger, counts); `includeDxl` optional |
| GET\|POST | `/diff?nsfPath=` | Compare two notes (`type`/`name`/`toName`) or note vs proposed DXL (POST body); field/column/comment + line hunks |
| GET | `/schedules?nsfPath=` | NSF-wide agent trigger/schedule inventory (`trigger=`, `scheduledOnly=` optional) |
| PUT | `/upsert?nsfPath=&type=` | Create-or-replace one note from DXL (JSON or text/xml); preserves UNID on replace; no compileAll. `type=acl` needs Manager |
| GET\|PUT\|DELETE | `/acl/entries` and `/acl/entries/{name}` | Structured ACL entry list / get / upsert / delete (JSON; Manager for writes; refuses `-Default-` / `LocalDomainServers` on delete) |
| GET\|PUT\|DELETE | `/acl/roles` and `/acl/roles/{name}` | ACL role list / get / create / delete (JSON; Manager for writes; refuses delete while assigned) |
| POST | `/copy?nsfPath=&type=&name=&toName=` | Copy a design element (optional `toNsfPath`). The target NSF needs Designer. 409 if the target name exists |
| POST | `/rename?nsfPath=&type=&name=&newName=` | Rename a design element. 409 if the new name exists |
| PATCH | `/patch?nsfPath=&type=&name=` | Safe patch of `comment` and/or `alias` (JSON body) |
| GET\|PUT | `/content?nsfPath=&type=&name=` | Binary payload as `contentBase64` for `image`, `fileresource`, `jar`, `dbicon` |
| POST | `/compile?nsfPath=` | Recompile All LotusScript, including LotusScript web service consumers and providers. Java web services with `%%source%%.jar` / `%%object%%.jar` stay uncompiled. A missing `Use` / `UseLSX` module is named on the error row. Provider `Use` lines are read from `$AssistAction`. The response lists XPages and custom controls whose `$ClassData0` is still missing |
| POST | `/database/inherit?nsfPath=&templateServer=` | Refresh design from the linked template (`Database.refreshDesign`). Domino/KEEP failures keep their own status — not coerced to 400 |
| GET | `/templates?type=` | List starter template names for a type (`kind` / `nsfPath` optional) |
| POST | `/defaults/preview?type=` | Preview the DXL an empty create would use |
| * | `/designnotes` and `/designnotes/{name}` | Typed CRUD for residual named notes (also in bulk export under `_designnotes`) |

Per-type CRUD stays under **`design-element`**.

**Templates** live in `kyber.nsf`, or whichever NSF `kyber.defaultNsf` names. An empty create copies an element of that type; `?template=` selects by case-insensitive name, otherwise the first match, and `?kind=` when the type has kinds. When the template database has no such element and `template` is omitted, Kyber uses the JAR starter under `resources/defaults`. Update those JAR files from `kyber_jar.nsf` with `tools/kyber-jar-nsf.ps1 -Sync` only when you choose to (dev only).

Element `type` is the API name (`form`, `about`, `image`, …). The folder is the Package Explorer name (`Forms`, `Resources`, `Resources/Images`, …). Bridge scripts in [`tools/`](../tools/):

```powershell
.\tools\export-to-repo.ps1 -RestUrl https://host:8880 -NsfPath test/app.nsf
# Writes .\domino\test\app.nsf-<replica id>\ in the current directory.
.\tools\export-to-repo.ps1 -RestUrl https://host:8880 -NsfPath test/app.nsf -OutDir D:\other-repo
# -OutDir is that repo's root. The NSF lands in D:\other-repo\domino\test\app.nsf-<replica id>\.
# A later export replaces that NSF folder and leaves other databases under domino\ alone.
.\tools\import-from-repo.ps1 -RestUrl https://host:8880 -NsfPath test/restored.nsf -InDir D:\other-repo
# -InDir may be the repo root when domino\ holds one NSF, or the NSF folder itself.
```

An export is a local tree under `domino/`. It is not committed. Folders follow Package Explorer. A path with directories keeps them: `mail/user.nsf` becomes `domino/mail/user.nsf-<replica id>/`. File names are `<design name>-<note id>.dxl`.

```
domino/<nsf path>-<replica id>/
  manifest.json                 # nsfPath, replicaId, type, path, name
  AppProperties/                # acl, application properties, xspdesign.properties
  Code/Agents/
  Code/Jars/
  Code/Java/                    # package path under here
  Code/ScriptLibraries/
  Code/WebServices/
  Code/WebServiceConsumer/
  Code/actions/
  Code/dbscript.lsdb-….dxl
  CompositeApplications/
  CustomControls/
  Folders/
  Forms/
  Framesets/
  Pages/
  Resources/                    # about, using
  Resources/Applets/
  Resources/DataConnections/
  Resources/Files/
  Resources/Images/             # includes $DBIcon
  Resources/StyleSheets/
  Resources/Themes/
  SharedElements/Columns/
  SharedElements/Fields/
  SharedElements/Navigators/
  SharedElements/Outlines/
  SharedElements/Subforms/
  Views/
  WebContent/                   # files outside WEB-INF
  WebContent/WEB-INF/           # faces-config, classes, xsp.properties
  XPages/
  .settings/
  .classpath-….dxl
  .project-….dxl
  build.properties-….dxl
  plugin.xml-….dxl
  _designnotes/                 # named notes with no Package Explorer folder
```

Package Explorer also shows JRE System Library, Plug-in Dependencies, Referenced Libraries, and Data. Those are not design notes. `.classpath` and `plugin.xml` carry the JRE and plug-in references. Jars stored in the NSF are under `Code/Jars`. `META-INF/MANIFEST.MF` is stored with the XPages project (`Bundle-SymbolicName: kyber_nsf`) so Designer can build a new Java element without a clean. Documents stay out of this export. A note with no name, such as the system view `$FormulaClass`, is left out.

`import-from-repo.ps1` reads `manifest.json` (`type` + path) and sends the DXL. The API removes `replicaid` before Domino reads it, so the target database keeps its own replica id.

After PUT, the API compiles LotusScript, script libraries first. A note that reports "Error processing use list module" after a restore usually means that code was not compiled. Re-import, or run Designer **Recompile All LotusScript**. Some complex libraries can still report syntax errors after a DXL round trip. Open those in Designer if needed.

**Residual named notes** (`designnote`): typed CRUD on `/designnotes`, and the same type in `/export` / `/import` under `_designnotes`. No JAR starter — create needs a DXL body. XPages project files (`.classpath`, `.project`, `plugin.xml`, `build.properties`, `.settings/`, `WEB-INF/` except `xsp.properties`, i18n `*.properties`) are `xpagesresource` on `/xpagesresources`. Percent-encode a slash in the path (`WEB-INF%2Ffaces-config.xml`). An empty create of `xpagesresource` copies the starter.

**Blank NSF baseline** (reference DXL, not starters): [`resources/defaults/blank/`](src/main/resources/defaults/blank/) — `*_default.dxl` files (`view_default`, `outline_default`, framesets, pages, …) plus `manifest.json`. Separate from top-level starter DXL (`defaults/view.dxl`, …); those may differ.

## Coverage (Domino Designer)

Sections follow Package Explorer. "In" = typed DXL CRUD; "Bulk" = `/export` and `/import` only.

### Included

| Designer section | Element | API |
|------------------|---------|-----|
| Forms | Forms | `/forms` |
| Views | Views | `/views` |
| Folders | Folders | `/folders` |
| Framesets | Framesets | `/framesets` |
| Pages | Pages | `/pages` |
| Shared Elements | Subforms | `/subforms` |
| Shared Elements | Fields | `/sharedfields` |
| Shared Elements | Columns | `/sharedcolumns` |
| Shared Elements | Outlines | `/outlines` |
| Code | Agents | `/agents` — kinds `lotusscript` \| `formula` \| `simpleaction` \| `java` \| `importedjava` |
| Code | Shared Actions | `/sharedactions/{name}` |
| Code | Script Libraries | `/scriptlibraries` — kinds `lotusscript` \| `javascript` \| `ssjs` \| `java` (defaults + empty-body create) |
| Code | Database Script | `/databasescript` (singleton) |
| AppProperties | Application Properties | `/applicationproperties` (singleton; GET/PUT update-only, no create/DELETE — always present with NSF) |
| AppProperties | Database icon (`$DBIcon`) | `/dbicon` (singleton; GET/PUT update-only, no create/DELETE — always present with NSF; not under `/images`; export folder `Resources/Images`) |
| WebContent/WEB-INF | Xsp Properties | `/xspproperties` (singleton; GET/POST/PUT/DELETE — note name `WEB-INF/xsp.properties`) |
| Resources | Images | `/images` |
| Resources | Files | `/fileresources` |
| WebContent | Files outside `WEB-INF` | `/webcontent` (a name under `WEB-INF` is rejected; those notes stay `xpagesresource`) |
| Resources | Style Sheets | `/stylesheets` |
| Resources | Themes | `/themes` |
| Resources | About Document | `/about` (singleton) |
| Resources | Using Document | `/using` (singleton) |
| XPages | XPages | `/xpages` (named — list/create + `/{name}` get/update/delete; not a singleton). First create of an XPage, `javasource`, or Java agent/script library runs `XPagesProject.ensure` (skeleton + heal/dedupe); empty `POST /database` does not. |
| Framesets | Framesets | `/framesets`. Post-import size repair via `DxlImportFixes` / `FramesetDxlFix` — see [`docs/dxl-roundtrip-fixes.md`](../docs/dxl-roundtrip-fixes.md). |
| Custom Controls | Custom Controls | `/customcontrols` (`.xsp` notes without XPage `K` flag; not Composite Components) |
| (XPages project) | `.classpath`, `.project`, `plugin.xml`, `build.properties`, `.settings/`, `WEB-INF/` except `xsp.properties` | `/xpagesresources` |
| Shared Elements | Navigators | `/navigators` |
| Code | Web Service Providers | `/webservices` |
| Code | Web Service Consumers | `/webserviceconsumers` |
| Code | Java (class/interface/enum) | `/javasources` — kinds `class` \| `interface` \| `enum` |
| Code | Jars | `/jars` |
| Resources | Data Connections | `/dataconnections` (export folder `Resources/DataConnections`) |
| Resources | Applets | `/applets` |
| Composite Applications | Wiring Properties | `/wiringproperties` |
| Composite Applications | Applications | `/compositeapplications` |
| Composite Applications | Components | `/compositecomponents` |
| AppProperties | ACL | `/acl` (singleton; also in bulk; export file `AppProperties/acl.dxl`) |
| (residual) | Named note with no Package Explorer folder | `/designnotes` (also bulk folder `_designnotes`) |

Singletons: most use `GET` / `POST` (create) / `PUT` (update) / `DELETE` on the collection path. Exceptions: **ACL** (GET/PUT, no DELETE); **Application Properties** and **`$DBIcon`** (GET/PUT only — always present with the NSF, no create/DELETE).

### Not a design export

| What you see | What happens |
|--------------|----------------|
| Note with no name (`$FormulaClass` and similar) | Omitted |
| Data (documents) | Omitted |
| JRE System Library, Plug-in Dependencies, Referenced Libraries | Not stored as design notes. Pointers live in `.classpath` and `plugin.xml`. `META-INF/MANIFEST.MF` is an XPages project file, symbolic name `kyber_nsf`. |

### Access

On a database that already exists, the limit is that NSF's ACL.

| ACL on the target NSF | Operations |
|--|--|
| Designer | list, get, create, update, delete of design (not the ACL) |
| Manager | replace the ACL, and delete the NSF when its category is KyberEnabled. `-Default-` and `LocalDomainServers` must remain in the new ACL. A Manager includes the Designer rights above. |

The design import (`PUT /import`) is not transactional. HTTP stays **200** when the request was processed; read `success`, `partial`, `failed`, and `results`. `partial` is true when some notes were written and later elements failed. The same import into a database that does not exist yet checks the server document privilege **Create databases & templates**. A blank field allows everyone, and a name in the field may be a user, a server, or a group. The import then creates the file, sets the category **KyberEnabled**, and imports the design. `POST /database` and `POST /database/fromTemplate` check that same privilege and create an NSF (empty, or from a template). `DELETE /database` needs Manager on an NSF whose category is KyberEnabled, and the same Create databases & templates privilege. The same import into a database that already exists uses the ACL table above. `GET /databases` uses the NotesDbDirectory file types. `fileType` defaults to `database` (1247). `more` is true when other databases of that type exist, and those paths are not returned.

A Manager is treated as allowed to create shared and personal folders/views and LotusScript/Java agents, including private ones. Domino does not store those checkboxes on a Manager entry. Delete documents stays a stored flag at every level, including Manager. Designer and below still need the checkbox stored on the ACL entry. `KeepConfig.nsf` cannot be created or deleted.

## Endpoints

Named types share the same CRUD shape: **list** `GET /{types}`, **create** `POST /{types}` (optional `?name=`; empty body + `?kind=&name=` for kinded types), **get/update/delete** on `/{types}/{name}`. WebContent, jars, applets, data connections, web service providers and consumers, wiring properties, and composite applications and components use that shape. Their tables are not repeated below. WebContent rejects a name under `WEB-INF`.

### Pages

A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first. Action-bar LotusScript `click` stays on the action.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/pages?nsfPath=` |
| POST | `/api/kyber-v1/pages?nsfPath=` (`text/xml` page DXL; optional `?name=`) |
| GET | `/api/kyber-v1/pages/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/pages/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/pages/{name}?nsfPath=` |

### Outlines

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/outlines?nsfPath=` |
| POST | `/api/kyber-v1/outlines?nsfPath=` (`text/xml` outline DXL; optional `?name=`) |
| GET | `/api/kyber-v1/outlines/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/outlines/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/outlines/{name}?nsfPath=` |

### Framesets

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/framesets?nsfPath=` |
| POST | `/api/kyber-v1/framesets?nsfPath=` (`text/xml` frameset DXL; optional `?name=`) |
| GET | `/api/kyber-v1/framesets/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/framesets/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/framesets/{name}?nsfPath=` |

### Forms

A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first. Built-in events such as `queryopen` stay in place. Action-bar LotusScript `click` stays on the action.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/forms?nsfPath=` |
| POST | `/api/kyber-v1/forms?nsfPath=` (`text/xml` form DXL; optional `?name=`) |
| GET | `/api/kyber-v1/forms/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/forms/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/forms/{name}?nsfPath=` |

### Views

A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first. Built-in events such as `queryopendocument` stay in place. Action-bar LotusScript `click` stays on the action.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/views?nsfPath=` |
| POST | `/api/kyber-v1/views?nsfPath=` (`text/xml` view DXL; optional `?name=`) |
| GET | `/api/kyber-v1/views/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/views/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/views/{name}?nsfPath=` |

### Folders

A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first. Action-bar LotusScript `click` stays on the action.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/folders?nsfPath=` |
| POST | `/api/kyber-v1/folders?nsfPath=` (`text/xml` folder DXL; optional `?name=`) |
| GET | `/api/kyber-v1/folders/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/folders/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/folders/{name}?nsfPath=` |

### Subforms

A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first. Action-bar LotusScript `click` stays on the action.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/subforms?nsfPath=` |
| POST | `/api/kyber-v1/subforms?nsfPath=` (`text/xml` subform DXL; optional `?name=`) |
| GET | `/api/kyber-v1/subforms/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/subforms/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/subforms/{name}?nsfPath=` |

### Shared fields

A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first. Built-in events such as `onchange` stay in place.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/sharedfields?nsfPath=` |
| POST | `/api/kyber-v1/sharedfields?nsfPath=` (`text/xml` sharedfield DXL; optional `?name=`) |
| GET | `/api/kyber-v1/sharedfields/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/sharedfields/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/sharedfields/{name}?nsfPath=` |

### Shared columns

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/sharedcolumns?nsfPath=` |
| POST | `/api/kyber-v1/sharedcolumns?nsfPath=` (`text/xml` sharedcolumn DXL; optional `?name=`) |
| GET | `/api/kyber-v1/sharedcolumns/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/sharedcolumns/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/sharedcolumns/{name}?nsfPath=` |

### Images

`$DBIcon` is excluded from the list — use `/dbicon`. `GET`, `PUT`, and `DELETE /images/$DBIcon` are refused. Image-typed helpers refuse that name as well.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/images?nsfPath=` |
| POST | `/api/kyber-v1/images?nsfPath=` (`text/xml` imageresource DXL; optional `?name=`) |
| GET | `/api/kyber-v1/images/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/images/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/images/{name}?nsfPath=` |

### Files

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/fileresources?nsfPath=` |
| POST | `/api/kyber-v1/fileresources?nsfPath=` (`text/xml` fileresource DXL; optional `?name=`) |
| GET | `/api/kyber-v1/fileresources/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/fileresources/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/fileresources/{name}?nsfPath=` |

### Style sheets

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/stylesheets?nsfPath=` |
| POST | `/api/kyber-v1/stylesheets?nsfPath=` (`text/xml` stylesheetresource DXL; optional `?name=`) |
| GET | `/api/kyber-v1/stylesheets/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/stylesheets/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/stylesheets/{name}?nsfPath=` |

### Themes

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/themes?nsfPath=` |
| POST | `/api/kyber-v1/themes?nsfPath=` (`text/xml`; prefer Designer-exported DXL; optional `?name=`) |
| GET | `/api/kyber-v1/themes/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/themes/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/themes/{name}?nsfPath=` |

### Navigators

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/navigators?nsfPath=` |
| POST | `/api/kyber-v1/navigators?nsfPath=` (`text/xml`; optional `?name=`) |
| GET | `/api/kyber-v1/navigators/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/navigators/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/navigators/{name}?nsfPath=` |

### ACL

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/acl?nsfPath=` (DXL plus structured `entries` and `roles`; `adminServer` when set) |
| PUT | `/api/kyber-v1/acl?nsfPath=` (`text/xml` `<acl>` DXL; requires Manager; `-Default-` and `LocalDomainServers` must remain or the call is **400**) |
| GET | `/api/kyber-v1/acl/entries?nsfPath=` |
| GET\|PUT\|DELETE | `/api/kyber-v1/acl/entries/{name}?nsfPath=` (JSON body on PUT: `level`, optional `flags[]` / `roles[]`; Manager for PUT/DELETE; protected deletes **400**) |
| GET | `/api/kyber-v1/acl/roles?nsfPath=` |
| GET\|PUT\|DELETE | `/api/kyber-v1/acl/roles/{name}?nsfPath=` (PUT creates role; DELETE refuses when still assigned) |

### About Document

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/about?nsfPath=` |
| POST | `/api/kyber-v1/about?nsfPath=` (`text/xml` helpaboutdocument DXL; empty → starter; **409** if exists) |
| PUT | `/api/kyber-v1/about?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/about?nsfPath=` |

### Using Document

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/using?nsfPath=` |
| POST | `/api/kyber-v1/using?nsfPath=` (`text/xml` helpusingdocument DXL; empty → starter; **409** if exists) |
| PUT | `/api/kyber-v1/using?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/using?nsfPath=` |

### Agents

Kinds: `lotusscript` (default), `formula`, `simpleaction`, `java`, `importedjava`. A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first, matching Designer save. A Java agent or Java script library write compiles the source and stores `%%object%%.jar`. GET returns those jars so a later PUT keeps the compiled classes. A PUT that changes the Java source recompiles even when the old jars are still in the DXL.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/agents?nsfPath=` |
| POST | `/api/kyber-v1/agents?nsfPath=` (`text/xml` agent DXL of any kind; optional `?name=`) |
| POST | `/api/kyber-v1/agents?nsfPath=&kind=&name=` (empty body → create from starter; **409** if exists) |
| GET | `/api/kyber-v1/agents/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/agents/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/agents/{name}?nsfPath=` |

### Script libraries

Kinds: `lotusscript` (default), `javascript` (client), `ssjs` (server JS), `java`. Web Service Consumers stay on `/webserviceconsumers`. `GET`/`PUT`/`DELETE /scriptlibraries/{name}` return **404** for a consumer. `POST /scriptlibraries`, `PUT /upsert`, and `PUT /import` with a consumer's name return **409** or fail that import element. A LotusScript class written as its own `<code event>` is stored in `declarations`, the same place Designer uses. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first, matching Designer save. `GET /lookup` and `GET /summary` report consumers as `webserviceconsumer` and providers as `webservice`.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/scriptlibraries?nsfPath=` |
| POST | `/api/kyber-v1/scriptlibraries?nsfPath=` (`text/xml` scriptlibrary DXL of any kind; optional `?name=`) |
| POST | `/api/kyber-v1/scriptlibraries?nsfPath=&kind=&name=` (empty body → create from starter; **409** if exists) |
| GET | `/api/kyber-v1/scriptlibraries/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/scriptlibraries/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/scriptlibraries/{name}?nsfPath=` |

### Java sources

Kinds: `class` (default), `interface`, `enum`.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/javasources?nsfPath=` |
| POST | `/api/kyber-v1/javasources?nsfPath=` (`text/xml`; optional `?name=`) |
| POST | `/api/kyber-v1/javasources?nsfPath=&kind=&name=` (empty body → create from starter; **409** if exists) |
| GET | `/api/kyber-v1/javasources/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/javasources/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/javasources/{name}?nsfPath=` |

### Shared Actions

A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first. Action `click` stays on the action.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/sharedactions?nsfPath=` |
| POST | `/api/kyber-v1/sharedactions?nsfPath=` (`text/xml` sharedactions DXL; optional `?name=`. Empty create requires `$ACTIONS`) |
| GET | `/api/kyber-v1/sharedactions/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/sharedactions/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/sharedactions/{name}?nsfPath=` |

### Database Script

A LotusScript class written as its own `<code event>` is stored in `declarations`. When the incoming DXL lists user Functions and then user Subs, those Subs are stored first.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/databasescript?nsfPath=` |
| POST | `/api/kyber-v1/databasescript?nsfPath=` (`text/xml`; empty → starter; **409** if exists) |
| PUT | `/api/kyber-v1/databasescript?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/databasescript?nsfPath=` |

### Application Properties

Always present with the NSF — update only.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/applicationproperties?nsfPath=` |
| PUT | `/api/kyber-v1/applicationproperties?nsfPath=` (`text/xml`; **404** if missing) |

### Database icon (`$DBIcon`)

Always present with the NSF — update only. Not listed under `/images`. `GET /export` carries the singleton and any extra `$DBIcon` clones as type `dbicon`. Extra clones set `clone=true`. `PUT /import` of several `type=dbicon` notes keeps those clones, including when a later chunk carries only a `clone=true` row. A lone `type=dbicon` without that flag updates the singleton. Image-typed helpers still refuse `$DBIcon`. `PUT /import` that creates an NSF writes the embedded 64×64 Kyber icon unless the payload already has a `dbicon`. Design refresh is allowed to replace it.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/dbicon?nsfPath=` |
| PUT | `/api/kyber-v1/dbicon?nsfPath=` (`text/xml` imageresource; **404** if missing) |

### Xsp Properties

Optional `WEB-INF/xsp.properties` (not always present on classic NSF).

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/xspproperties?nsfPath=` |
| POST | `/api/kyber-v1/xspproperties?nsfPath=` (`text/xml`; empty → starter; **409** if exists) |
| PUT | `/api/kyber-v1/xspproperties?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/xspproperties?nsfPath=` |

### XPages

Named type (many per NSF) — same CRUD shape as forms/pages, not a singleton. Creating an XPage, Java agent, imported-Java agent, Java script library, or Java source runs **`XPagesProject.ensure`**:

1. **Create-if-absent** for missing skeleton notes: `plugin.xml`, `META-INF/MANIFEST.MF`, `.project`, `Local/plugin/Activator.java`, `.classpath`, `build.properties`, `faces-config`, compiled Activator when importable, `xsp.properties`.
2. **Heal / dedupe** when Designer pollution is present: duplicate `.classpath` / `plugin.xml`, a `Local/` source entry in `.classpath`, or `class="plugin.Activator"` on `plugin.xml`.

The stored `.classpath` is JRE + plug-in containers only (not Designer's temp `Local/` folder). Stored `plugin.xml` omits the Activator class attribute so Designer does not require a Local source path that it does not persist. The create response includes **`xpagesProject`**: `{ ensured, projectName, created[], skipped[], failed[], repaired[] }`. Soft failures land in `failed`; repairs (for example `.classpath`) land in `repaired`. Empty `POST /database` does not run ensure.

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/xpages?nsfPath=` |
| POST | `/api/kyber-v1/xpages?nsfPath=` (`text/xml`; prefer Designer-exported DXL; optional `?name=`; empty body + `?name=` → starter with that `$FileNames`; runs ensure; may return `xpagesProject`. A write without `$ClassData0` compiles `xp:view` markup and the core/extended `xp:` controls and stores the classes) |
| GET | `/api/kyber-v1/xpages/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/xpages/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/xpages/{name}?nsfPath=` |

### Custom Controls

XPages Custom Controls (Designer "Custom Controls") — `.xsp` design notes with `$Flags` like `gC~4;` (no `K`). Not the same as Composite Components (bulk type `compositecomponent`).

| Method | Path |
|--------|------|
| GET | `/api/kyber-v1/customcontrols?nsfPath=` |
| POST | `/api/kyber-v1/customcontrols?nsfPath=` (`text/xml`; Designer-exported DXL; optional `?name=`) |
| GET | `/api/kyber-v1/customcontrols/{name}?nsfPath=` |
| PUT | `/api/kyber-v1/customcontrols/{name}?nsfPath=` (`text/xml`; **404** if missing) |
| DELETE | `/api/kyber-v1/customcontrols/{name}?nsfPath=` |

## Install

The server install is in the [repository README](../README.md#install): copy the release JAR to `%DRAPI_HOME%\libs\infoware-kyber.jar`, remove older Kyber and legacy design JARs, then `tell restapi quit` and `load restapi`. `tell restapi reload` does not load a replaced JAR.

Build from this directory and install in one step:

```powershell
cd extension
$env:DRAPI_HOME = "C:\Domino\restapi"
.\build.ps1 -InstallToDrapi
```

**Output:** `target/infoware-kyber.jar`, copied to `%DRAPI_HOME%\libs\infoware-kyber.jar`. JDK 21 and Maven 3.9 or newer. The script reads `keep-core`, `keep-extension`, and `keep-jnx-ext` from `%DRAPI_HOME%`.

## Logging

Kyber uses `java.util.logging` under `se.infoware.domino.kyber` (`KyberLog`). INFO covers create/update/delete/import/ensure/compile; WARNING covers soft failures and repairs (including XPages heal). Enable FINE on that logger for per-element import detail. Filter the Domino/KEEP console on that name.

## Tests

Unit tests (JUnit 5, no Domino) live under `extension/src/test/java`. Covered: DXL helpers, kind adapters, classpath starters, XPages ensure policy, alphabetical NSF pick helper, blank baseline resources, OpenAPI shape (incl. always-present GET/PUT-only and `xpagesProject` on Java/XPage creates).

```powershell
cd extension
.\build.ps1   # runs mvn package (includes tests)
..\tools\run-hosted-unit.ps1             # Domino-free suite (CI unit-hosted)
..\tools\run-dependency-check.ps1        # OWASP Dependency-Check on the hosted Maven graph
..\tools\run-unit-tests.ps1              # full unit with DRAPI_HOME
..\tools\run-spotbugs.ps1 -Hosted        # SpotBugs + Find Security Bugs on KEEP stubs (CI)
..\tools\run-spotbugs.ps1                # same fail-list on the full KEEP build; needs DRAPI_HOME
..\tools\run-lab-suite.ps1 -SkipCertificateCheck  # version sync + Java format + Dependency-Check + full unit + SpotBugs + must-pass smoke
..\tools\smoke-kyber-api.ps1             # must-pass live smoke
..\tools\smoke-kyber-api.ps1 -Extended   # + Local/ heal (nightly / pre-release)
```

CI `sonar` sends the hosted compile and the JaCoCo report to SonarQube Cloud. SonarQube Cloud then decorates the pull request with the quality gate and any new issues.

Live smoke against DRAPI. `tools/smoke-kyber-api.ps1` first checks **401** without a bearer token and **403** **Not Kyber enabled** on `names.nsf`, then creates `kybertest.nsf` and runs list/create/get/put/delete for every typed CRUD collection (including agent, script-library and Java-source kinds), plus singleton create/update and get/put for application properties, the database icon and the ACL. Each created element is written again with `Hello World` and read back. LotusScript, formula and simple-action agents are then run, and each run writes `Hello World` onto a document. The LotusScript agent calls `SmokeLibLs`. Deleted elements are created again so the NSF stays populated. Domino URL commands then open the database, form, page, about document, using document, view, folder, navigator, frameset, icon, image, file, stylesheet, agents, web service and XPage. `?CreateDocument` saves a document that the view, `?OpenDocument` and `?EditDocument` show as `Hello World`, and `?DeleteDocument` removes it. The run exports `kybertest.nsf` and imports that tree into `kybersmoke-import.nsf`. The imported design keeps the target database's replica id. Default smoke asserts XPages project health (no `Local/` in `.classpath`, no Activator class on `plugin.xml`); `-Extended` also pollutes `.classpath` and checks that the next Java create reports `xpagesProject.repaired` and heals it:

```powershell
.\tools\smoke-kyber-api.ps1
# default NSF: kybertest.nsf  (optional: -NsfPath other.nsf)
```

Note: KEEP often maps `KeepExceptionNotFound` to HTTP **400** (message still says “not found”); OpenAPI documents 404. The smoke accepts either.

## Manual test

Use your REST base URL (see `.env.example` / `.env.drapi`).

```powershell
$base = "https://your-host:8880"
$nsf = "apps/mydb.nsf"

$auth = Invoke-RestMethod -Method POST -Uri "$base/api/v1/auth" `
    -ContentType "application/json" `
    -Body '{"username":"user","password":"***"}'
$token = $auth.bearer
$headers = @{ Authorization = "Bearer $token" }

# Form
$formDxl = @"
<?xml version='1.0'?>
<!DOCTYPE form SYSTEM 'xmlschemas/domino_14_5_1.dtd'>
<form name='HelloForm' xmlns='http://www.lotus.com/dxl' version='14.5'
 publicaccess='false' designerversion='8.5.3' renderpassthrough='true'>
<body><richtext>
<pardef id='1'/>
<par def='1'><field type='text' kind='editable' name='Subject'/></par>
</richtext></body>
<item name='$$ScriptName' summary='false' sign='true'><text>HelloForm</text></item>
</form>
"@
Invoke-RestMethod -Method POST -Uri "$base/api/kyber-v1/forms?nsfPath=$nsf" `
    -Headers $headers -ContentType "text/xml" -Body $formDxl

# View
$viewDxl = @"
<?xml version='1.0'?>
<!DOCTYPE view SYSTEM 'xmlschemas/domino_14_5_1.dtd'>
<view name='HelloView' xmlns='http://www.lotus.com/dxl' version='14.5'
 showinmenu='true' publicaccess='false' designerversion='8.5.3'
 unreadmarks='none' onopengoto='lastopened' onrefresh='displayindicator'>
<code event='selection'><formula>SELECT Form = "HelloForm"</formula></code>
<column itemname='Subject' width='20' resizable='true'>
<columnheader title='Subject'><font size='9pt'/></columnheader></column>
</view>
"@
Invoke-RestMethod -Method POST -Uri "$base/api/kyber-v1/views?nsfPath=$nsf" `
    -Headers $headers -ContentType "text/xml" -Body $viewDxl
```

## Layout

```text
extension/
  src/main/java/se/infoware/domino/kyber/
    dbrequests/design/       per-type CRUD + shared DesignDxl / DesignCrud
    handlers/design/         AbstractImportDxlHandler + Create*/Update* for text/xml body
  src/main/resources/
    config/config.json       # versions.kyber → route /api/kyber-v1 + openapi.kyber.json
                             # tags design-element + design-handler (not tag "design" — avoids HCL Setup clash)
    openapi/openapi.kyber.json
    kyber.properties         # kyber.defaultNsf=kyber.nsf
    defaults/                # embedded starter DXL (+ blank/ baseline)
```

## Adding another design type

1. OpenAPI paths + `operationId`s (`listX`, `getX`, `createX`, `updateX`, `deleteX`) under tag **`design-element`**; `/export`, `/import`, and `/validate` under **`design-handler`**
2. `dbrequests/design` handlers (JNX list/get/delete, DXL import via `DesignCrud` / `DesignDxl`)
3. `handlers/design/CreateX` and `UpdateX` extending `AbstractImportDxlHandler` for `text/xml` **POST** (create) and **PUT** (update)
4. Document the type in this README table

Do **not** use OpenAPI tag `design` — that maps HCL Setup's Design verticle package. The catalog version id must stay **`kyber`** (see `config.json`).