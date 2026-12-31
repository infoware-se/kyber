# DXL round-trip fixes

Kyber create/update/import uses Domino DXL. Export → import is not always lossless. When a gap is confirmed, we:

1. Add a focused fixer class (for example `FramesetDxlFix`)
2. Register it in `DxlImportFixes` (`REGISTERED_FIXES` + `afterImport`)
3. Document it in the table below
4. Cover the fragile attribute in unit tests and `tools/smoke-dxl-roundtrip.ps1`

Do **not** depend on optional server templates (for example `defaultdesigns.ntf`) for product behaviour. Prefer post-import repair from the DXL the caller already sent.

## Known Domino loss (normalize ROUND_TRIP)

Public `/diff` uses **volatile-only** strips (identity / timestamps / signer). Round-trip `Normalize-Dxl` / `DesignDiff.normalizeForDiff` additionally treat these as known Domino rewrite/drop (see `DesignDiff.KNOWN_DOMINO_LOSS`): `$Flags`, `$Readers`, `$LANGUAGE`, default `conflictaction`, empty web `onClick`/`javascript`, soft `alias=name`, `readingorder`. Arabic forms can gain `<run readingorder='righttoleft'>` around bare punctuation (`iwaredir` `UltraliteStylesheet`); ROUND_TRIP unwraps runs whose only attribute is `readingorder`. Do not fold new semantic loss into volatile `/diff` without an explicit product decision.

## Catalog

Registered `DxlImportFixes` / `prepareIncoming` first; related in-import cleanups in the same table so nothing hides in a side section.

| Fix id / area | Type | Symptom | Fix |
| --- | --- | --- | --- |
| `frameset_empty_cells` | `frameset` | Domino export emits nested `<frameset …/>` with no children; importer error 6925 | Pre-import: `DxlImportFixes.prepareIncoming` expands empty nested `<frameset …/>` to N `<frame/>` from `columns`/`rows` (`FramesetDxlFix`) |
| `frameset_columns_rows` | `frameset` | `columns` / `rows` (e.g. `239px 1`) wrong after import; `$FrameSet` rebuilt badly; nested framesets need the same repair in document order; **sign can rebuild `$FrameSet` again**; same-title Notes/Web siblings made `getFrameset(name)` repair the wrong note; hide-variant REPLACE can leave a JNX layout tree that does not match the DXL nest, and walking that tree flattens nested sizes; frameset names such as `$fsLaunch>=190` contain `>`, so a naive tag regex missed `columns=`; JNX `Frameset.save()` flattens nested `<frameset>` children; `compileAll` `compileLotusScript` on framesets does the same | Parse frameset tags with quoted-attr-safe regex. Set JNX `FramesetOrientation` from DXL `columns`/`rows` only when live sizes differ. Re-REPLACE incoming DXL after sign, and again last when nest or sizes drifted. Resolve the live note by UNID, then title+`hide=` (`FramesetDxlFix.findImported`). Skip the JNX size walk when layout node count differs from the DXL `<frameset>` list. `compileAll` skips framesets without LotusScript. Hide-variant finalize runs the same repair (`DesignElementImport.finishFramesetRepair`). Repair failures fail the import element. Layout or `$Flags` save that hits `0x2dc` signs and retries |
| `frameset_client_hide` | `frameset` | Domino DXL import drops frameset `hide='mobile'` (`ias_servers` `$ViewFrameset` exports without `hide=`). Pages keep `hide='notes web mobile'` | After the last frameset REPLACE, rewrite `$Flags` client bits `n`/`w`/`1` from the incoming DXL `hide=` (`FramesetDxlFix.restoreClientHide`). Hide restore failures fail the import element |
| Hide-sibling named CRUD | `form` / `page` / `frameset` / `view` / `folder` / `subform` / `agent` / `outline` / `navigator` / `scriptlibrary` / `sharedfield` / `sharedcolumn` / `image` | `GET`/`PUT`/`DELETE` by title returns or REPLACE:s the first same-title hide sibling (`getForm(name)` and the other Domino name lookups), so a Notes/Web pair cannot be addressed | Resolve by UNID, then title+`hide=` (`HideSiblings`). Query `hide=` selects the sibling. Same-title copies that share one hide resolve to one note. Distinct hide siblings without `hide=` are HTTP 409. Import delete with a DXL UNID or `hide=` removes that one sibling. A name-only import delete still drains same-title notes. A delete-only `PUT /import`, and a batch where every element fails before DXL import, skip `compileAll` and `DxlImporter.getResultLog`; calling those on an unused importer panicked nrestapi (`LockMemHandle` handle 0x0) on 2026-12-21. PUT stamps identity from the matching sibling before REPLACE |
| Orphan XPage classes | `xpage` / `customcontrol` | HTTP 404 when `$ClassData0` missing but index items remain | `DesignElementImport.dropOrphanXspClasses` before/after sign |
| `scriptlibrary_class_declarations` | `scriptlibrary` / `agent` / `form` / `page` / `subform` / `view` / `folder` / `databasescript` / `sharedfield` / `sharedactions` / `about` / `using` / `navigator` | A LotusScript class written as its own `<code event>` named after the first method stays outside `declarations`. Designer keeps classes in `declarations`. Opening a script library then moves the class (`ias.nsf` `IASControls` / `IASProbe`). On an agent, Designer reports `Statement is illegal in CLASS block: CLASS` while `POST /compile` can still succeed (`ProbeAgentClass` on `kyber_issue13_subs.nsf`) | Pre-import: `DxlImportFixes.prepareIncoming` moves `Class` … `End Class` blocks, including a leading `%REM` comment, into `declarations` and drops the emptied method-named event (`ScriptLibraryDxlFix`). A class inside a shared action is stored in that action's `declarations`. About and Using DXL has no `<code>` child (`background?, body, item*`). Navigator DXL is a `<note>` of items; hotspot LotusScript stays in `$ViewMapDataset`. Incoming `<code>` on those types is rewritten, then Domino drops it |
| `scriptlibrary_options_layout` | `scriptlibrary` / `agent` / `form` / `page` / `subform` / `view` / `folder` / `databasescript` / `sharedfield` / `sharedactions` / `about` / `using` / `navigator` | Incoming LotusScript often stores `Const` / `Dim` / `Type` / `Class` / `Declare` and every `Sub` / `Function` / `Property` inside `<code event='options'>`. Designer save keeps `Option` / `Use` / `UseLSX` in `options`, moves declarations into `declarations`, and stores each method in its own event. Opening a Kyber-imported note then shows yellow underlines: `Variable … will be moved to the Declarations section` and `Method … will be moved to its own section`. A library method left in `options` also makes `Use` of that library underline in callers (`bracca.nsf` `BraccaLib` / `ApplyProposal`; `ProbeLib` / `ProbeAgent` on `kyber-ls-lab.nsf`) | Pre-import: `DxlImportFixes.prepareIncoming` moves those declaration statements into `declarations` and writes each method as its own `<code event>` (`ScriptLibraryDxlFix`). `Sub Initialize` becomes `initialize`. A form `Sub Queryopen` becomes `queryopen`. Already-split Designer notes stay unchanged |
| `scriptlibrary_sub_function_order` | `scriptlibrary` / `agent` / `form` / `page` / `subform` / `view` / `folder` / `databasescript` / `sharedfield` / `sharedactions` / `about` / `using` / `navigator` | A LotusScript note whose user events are Functions followed by Subs is stored in that incoming order. Designer save then writes the Subs first and the Functions after, keeping relative order inside each group (`ProbeSubs` and `ProbeAgentSubs` on `kyber_issue13_subs.nsf`). Interleaved Designer-saved libraries such as `IASControls` stay as written. Built-in events such as form `queryopen`, view `queryopendocument`, and shared field `onchange` stay in place. Action-bar `click` stays on the action | Pre-import: `DxlImportFixes.prepareIncoming` moves those Sub events ahead of the Function events in the same action or among note-level events (`ScriptLibraryDxlFix`) |
| `xpage_compiled_classes` | `xpage` / `customcontrol` | A named XPage create kept `$FileNames` `newxpage.xsp` and `Newxpage` classes, so HTTP opened the starter file name. Empty create skipped `Document.sign` when `$ClassData0` was present, and HTTP then returned 403. A source-only POST or a PUT that changed `$FileData` stored the page without `$ClassData0`, and `OpenXPage` returned 404 (`ProbeXpage.xsp` / `KyberXpage.xsp` on `kyber-none.nsf`) | Named create rewrites `$FileNames` and compiled class names (`XPagesCompiled.withFileName`). REPLACE copies live classes back when the page source did not change, and drops stale classes when it did. After import, missing classes are rebuilt from `$FileData` for `xp:view` markup and the core/extended `xp:` controls, including `xp:viewPanel` (`XPagesCompile`). A source-only `ProbeViewPanel.xsp` on `kyber-remain4.nsf` previously stored no `$ClassData0` because compile rejected `<viewPanel>`. The note is signed with `Document.sign`, which keeps `$ClassData0` |
| `signature_export` | `outline` / `fileresource` / `stylesheet` / `agent` | Empty create signs the note. COM `IsSigned` is true, and GET DXL still omits `wassignedby` for outlines, file resources, style sheets, and formula agents (`ProbeOutline` on `kyber-none2.nsf`). A later COM sign as the Notes user still left GET without `wassignedby` | GET restores `<wassignedby>` from the live note signer or `verifySignature` when the note is signed or still has `$Signature`. Formula, simple-action, and Java agents can be signed with an empty COM signer; GET then uses the current ID name (`SignatureDxlFix`). Named GET for hide types, file resources, and style sheets uses that repair |
| `java_object_jar` | `agent` / `scriptlibrary` | DXL import of a Java agent or Java script library stores source and writes an empty 22-byte `%%object%%.jar`. `OpenAgent` then returns HTTP 200 `Agent done` while the Domino console shows `NotesContext not initialized` and `RuntimeFileSystem.listJars()` is null. GET omits both jars, so a later PUT of exported DXL drops compiled classes again (`ProbeAgentJava` on `kyber-java-lab.nsf`; `SmokeAgentJava` on `kybertest.nsf` still runs because smoke attached compiled classes outside Kyber). After GET splices those jars, a PUT that changes `<java>` source while keeping the old `%%source%%.jar` leaves the live source unchanged (`SmokeLibJava` hello restore on `kybertest.nsf`) | Pre-import: drop `%%source%%.jar` and `%%object%%.jar` so Domino stores the DXL `<java>` body. After import: restore a non-empty incoming `%%object%%.jar` when the DXL Java source still matches `%%source%%.jar`. Otherwise compile the Java source with `javac` and `Notes.jar` and attach `%%source%%.jar` plus `%%object%%.jar`. A source-only PUT recompiles when the live source jar no longer matches. GET splices those live jars back into the exported DXL |
| LotusScript compile | `agent` / `scriptlibrary` / `webservice` / `webserviceconsumer` | Empty module until compile; per-note compile often fails before `Use` deps exist. `compileAll` on formula / simple-action / Java agents and shared fields without LotusScript throws `Note item not found (0x222)` and made `PUT /import` `success=false`. LotusScript web service consumers export as `<note class='filter'>` with `$ScriptLib`, so `compileAll` skipped them as script libraries and left `$ScriptLib_O` stale. Providers export `$AssistAction` and were not walked at all, so `$AssistAction_Ex` / `$AgentHScript_O` stayed missing after a source-only PUT. A missing `Use` / `UseLSX` module compiles as `LotusScript Error - Syntax Error. (error code: 0x2f13)` while Designer names the module | Soft-fail in `DesignElementImport.compileLotusScript`; ordered retry via `DesignLotusScriptCompile.compileAll` after bulk import. `compileAll` walks About, Using, and navigators and skips those notes when the export has no `<lotusscript>`. It also skips non-LotusScript libraries, agents, shared fields/columns, and framesets. Frameset compile rebuilds `$FrameSet` and flattens nested framesets. LotusScript consumers and providers compile after create/update/import and in `POST /compile` as `webserviceconsumer` / `webservice`. Java consumers and providers stay uncompiled, including notes that carry `%%source%%.jar` / `%%object%%.jar`. `compileAll` retries script libraries after consumers and providers, because a library such as `IASAgentHandler` can `Use` a consumer and call `PostData`. A compile error row names each missing `Use` / `UseLSX` module. Provider `Use` lines are read from decoded `$AssistAction` `rawitemdata`. `UseLSX "*…"` is treated as a system module. Provider compile rewrites `$AssistVersion` to the compile timestamp; ROUND_TRIP strips that item. `/scriptlibraries/{name}` returns 404 for a consumer. Creating a script library or consumer under the other kind's name returns 409 so UPSERT cannot rewrite the live note. `PUT /import` of a script library onto a live consumer, or a consumer onto a live script library, fails that element instead of rewriting the note. `/lookup` and `/summary` report consumers as `webserviceconsumer` and providers as `webservice`. Chunked smoke passes `compile=false` until the last chunk so `compileAll` runs once — NSF-wide compile after every chunk has returned Invalid memory access on large mail templates |
| Shared Actions identity | `sharedactions` | Domino DXL omits `name` / `$TITLE` / `$$ScriptName` while live note is `$ACTIONS`. A create with another name imported `$ACTIONS` and then returned 500 | `DesignDxl.ensureSharedActionsDxl` before import. Named CRUD and import reject a name other than `$ACTIONS` with 400 |
| Design comment `$Comment` | `view` / `folder` / `frameset` | DXL import keeps a `comment` attribute and drops a `$Comment` item. After empty create strips the Designer help URL, GET omits the comment, so a later PUT that writes `$Comment` left the view comment blank (`SmokeView` on `kybertest.nsf`) | After import, `CommentUpdate` stamps `$Comment` onto the note when the DXL has no `comment` attribute. A `comment` attribute still wins |
| Duplicate `$Comment` | `theme` | Empty create GET exports `$Comment` as `<text/>`. A later PUT that appends a second `$Comment` makes Domino store `$TITLE`, `$Flags`, and `$FileNames` as text lists. GET then returns 404 Theme not found (`ProbeThemeTwo.theme` on `kyber-starter-fix.nsf`) | Pre-import: `DesignDxl.collapseCommentItems` keeps the last non-empty `$Comment` |
| `exact_title_dedup` | all named types | Template ships full note + empty same-title shell | `ExactTitleDedupFix` drops only empty shells (`contentScore==0`) when a richer sibling exists; never collapses two non-empty notes; skips groups with distinct `hide=`, `$LANGUAGE`, or root `language=` (Shared Actions `language='en'` vs empty); import response may include `deduped[]` |
| `tablerow_orphans_empty` | `subform` / `form` / `page` | Export puts `<par>` / `<compositedata>` under `<tablerow>`; importer error 6922 | `DxlImportFixes.prepareIncoming` → `TableDxlFix.prepareIncomingDxl` wraps orphans in `<tablecell>` (skips rows that contain nested `<table>`) |
| `tablerow_orphans_empty` | `subform` / `form` / `page` | Rowspan placeholders as `<tablerow/>` → "Expected end of tag tablerow" (mail `SignatureOption*`) | Same `TableDxlFix` expands empty rows to `<tablerow></tablerow>` |
| Template ACL gaps | `acl` | Template ACL DXL omits `-Default-` / `LocalDomainServers` → bulk import aborted | `DesignDxl.ensureProtectedAclEntries` in `DxlDesignPatch.importAcl` |
| ACL JNX replace | `acl` | Domino DXL importer accepts `<acl>` and leaves the live ACL unchanged, including `maxinternetaccess`, create flags, and `adminservermaymodify` | `DesignAcl.replaceFromDxl` writes entries, roles, admin server, and uniform access through JNX, including DXL create flags (`createlsjavaagents`, `createpersonalagents`, `createpersonalviews`, `createsharedviews`, `createdocs`). `maxinternetaccess` is set with `NSFSetMaxPasswordAccess`. `adminservermaymodify='authorreaderfields'` is ACL flag `ADMIN_READERAUTHOR` via `ACLSetFlags`. ROUND_TRIP normalize sorts `aclentry` by name because `LocalDomainServers` cannot be removed and Domino export order is not stable |
| Replication formulas | `designnote` | `$ReplFormula` notes are not app design; RT find/sign fails (incl. empty `$ReplFormula` text, e.g. ias_servers `CN=…`) | Skip export in `BulkOnlyNotes` via `hasItem("$ReplFormula")`; soft-warn if residual designnote missing after import |
| `paren_soft_name` | `view` / `folder` / `form` / `subform` | Titles equal after stripping one outer `(…)` pair + lowercasing (`(Activities)`/`Activities`) → DXL upsert keeps one | `ParenSoftNameFix`: stage under unique names, then in-place `$TITLE` rename (preserves `\|` aliases) |
| `image_fileresource_soft_name` | `fileresource` | Same soft identity as images (lower + strip `_`); e.g. `dijit/_Calendar.js` / `dijit/Calendar.js` | `ImageSoftNameFix` stages `fileresource` too |
| `picture_button_hidewhen` | `form` / `subform` / `page` | `<code event='hidewhen'>` under `<picture>`/`<button>` → importer 6942 | `DxlImportFixes.prepareIncoming` → `PictureDxlFix` strips those code children (pardef hidewhen kept) |
| Exact-title dups vs paren soft | `form` / `view` / … | Two notes with the **same** exact title share a soft key; staging+CREATE crashed Domino when they were true copies | `ParenSoftNameFix` stages only when **distinct** exact titles share a soft key (`(Name)`↔`Name`) |
| `hide_client_variant` | Named classic types (`form`, `frameset`, `page`, `view`, `folder`, `subform`, `agent`, `outline`, `navigator`, `scriptlibrary`, `sharedfield`, `sharedcolumn`, `image`) | Same title, different Designer hide flags (Notes / Web / Mobile → DXL `hide=…`) → UPSERT keeps one (`missingDup`) | `HideVariantFix`: UPSERT first under real title; stage rest; `Document.copyToDatabase` + UNID `REPLACE` body; delete staging. NSF claims read live `hide=` from exported DXL, then `$Flags` `n`/`w`/`1`. `ImageSoftNameFix` leaves exact same-title image pairs so this pass can see Notes/Web siblings such as `$PlusMinus.gif` |
| `same_title_dup` | Named types except true singletons (`acl`, `applicationproperties`, `about`, `using`, `databasescript`). Extra `type=dbicon` `$DBIcon` clones are staged, including a lone export row with `clone=true`; a lone `dbicon` payload without that flag still updates the singleton | Same exact title and same hide flags, often with **different** DXL bodies (agents, `$ACTIONS` language copies, extra `.classpath` / `plugin.xml` / `WEB-INF/xsp.properties`) → UPSERT keeps one | `SameTitleDupFix` after Hide: UPSERT first; stage rest (`CREATE`); clone primary; UNID `REPLACE`; delete staging. Shared Actions extras skip the staging CREATE because Domino DXL import writes `$ACTIONS` regardless of name. Image, file-resource, and extra `dbicon` extras also skip staging CREATE because lookup soft-matches titles. After REPLACE, restore `$LANGUAGE`, any staged DXL items that are still missing or different (`$BabelInfo`, `$LastBuildTime`, `$TemplateBuildDate`, …), and image/file payload bytes when clone REPLACE keeps the primary gif/jpeg. Items that already match are left alone so datetime `dst='true'` survives. Image clones drop an injected `$MimeType` only when the source omitted that item; file resources keep `$MimeType` because DXL stores MIME as root `mimetype=`. A final UNID REPLACE writes item order, datetime `dst`, and root `mimetype` / `refresh` together so a later REPLACE cannot drop those attributes. Extra `$DBIcon` clones travel as `type=dbicon` with `clone=true` and are staged the same way, including when a later import chunk carries only that clone; Domino DXL REPLACE of `$DBIcon` still hits the live singleton, so the clone is renamed to the staging title for those REPLACE passes and then renamed back. Image-typed helpers still refuse `$DBIcon`. NSF claims count live same-title notes so chunked import does not overwrite. Custom control staging titles keep the `.xsp` suffix so `CustomControls` still recognizes the note. Skips notes already staged by Image / Paren / Hide. Includes `xspproperties` even though `DesignBulkTypes.isSingleton` is true |
| View lookup | `view` | Folder-style names (`_Admin\…`) not found via `getView(name)` after import | Alias + title scan fallback in `DesignElementImport` |
| `view_readers` | `view` / `folder` | Source role readers → note missing/`0x1` when target ACL lacks those roles | `DxlImportFixes.prepareIncoming` → `ViewDxlFix` strips `$Readers` only when a bracketed role is missing from the target ACL (keeps readers after ACL import); logs `missingRoles=[…]` via `KyberLog` |
| `view_readable_defaults` | `view` | View DXL that omits color attributes is stored as `bgcolor='black'` and `headerlinecount='0'`. The web view is then black (`ProbePlainView` on `kyber-issues-lab.nsf`) | Pre-import: `ViewDxlFix` fills omitted `bgcolor`, `headerlinecount`, `unreadcolor`, `headers`, `altrowcolor`, and `headerbgcolor` from the starter view |
| `subformref_in_par` | `form` / `subform` / `page` | `<subformref>` inside `<par>` is dropped; the paragraph stays empty (`ProbeFormPar` on `kyber-issues-lab.nsf`). A sibling `<subformref>` is kept | Pre-import: `SubformRefDxlFix` lifts the reference out of the paragraph |
| `image_mime_imagename` | `image` | DXL import drops `imagename`. When `$MimeType` is also omitted, HTTP serves PNG bytes as `image/jpeg` (`ProbePng.png` on `kyber-issues-lab.nsf`) | Pre-import: add `imagename` and `$MimeType` from the payload or file name. After import: stamp `$MimeType`. GET puts `imagename` back when Domino export omitted it |
| `sharedcolumn_value_formula` | `sharedcolumn` / `view` / `folder` | When the column formula equals `itemname`, Domino stores a field column and omits `<code event='value'>` (`ProbeSharedColumn` / `ProbePlainView`). A formula that differs from `itemname`, or an `itemname` that starts with `$`, is kept | After import: `CollectionColumn.setFormula` writes the incoming formula back. GET splices a live formula into exported DXL when Domino omitted it |
| `compositeapplication_empty_starter` | `compositeapplication` | Empty create keeps a Notes Discussion composite and `[rep_id]` placeholders inside `$FileData`. Changing the payload length, or moving the binary tail, returns importer error 519. After the XML prefix is emptied, HTTP still served Discussion titles from the binary tail (`ProbeCompositeFresh` on `kyber-left2.nsf`) | Pre-import: replace the XML prefix with an empty composite titled with the design name, keep the 42-byte header and binary tail, blank leftover Discussion titles in that tail, and bind leftover `[rep_id]` tokens without changing payload length (`CompositeApplicationStarter`) |
| `wiringproperties_empty_starter` | `wiringproperties` | Empty create keeps the IBM Property Broker WSDL and compiled mail actions in `$Body` | Pre-import: replace the WSDL prefix with empty wiring named for the design, keep the header and binary tail, and drop `$Body` (`WiringStarter`) |
| `formula_dnt_begin` | `form` / `subform` / `page` | `REM {DNT Begin}; …` without End → importer 1301 | `DxlImportFixes.prepareIncoming` → `FormulaDxlFix.prepareIncomingDxl` strips unmatched Begin |
| `shared_alias_collision` | named types (e.g. `frameset`, mail `form`) | Two notes share a DXL `alias` token (including a later `\|`-separated token, or a token already claimed by an earlier chunk / NSF note) → Domino import keeps one; presence `missingAbsent` | `AliasCollisionFix.prepareBatch` before bulk import: split all alias tokens, keep the colliding token on one note (prefer `name==token` / NSF owner), strip it from others; `claimsFrom(db)` so chunked PUT /import does not collapse across requests |
| `image_fileresource_soft_name` | `image` | Titles equal after lowercasing + stripping `_` (e.g. `V14Folder_Grey.png` / `V14foldergrey.png`) → DXL upsert keeps one; source NSF can hold both | `ImageSoftNameFix`: stage under unique names, then in-place `$TITLE` rename (no DxlImporter); same path for `fileresource`. Exact same-title groups are left for Hide / SameTitle |

### Live coverage set (2026-11-02)

`tools/run-bulk-roundtrip-advanced.ps1` defaults to **every `.ntf` on the Domino server**:

1. `tools/ensure-domino-ntf-copies.ps1` — `CreateFromTemplate` → `kyber_ref\rt_ntf_<name>.nsf` + `KyberEnabled` (map in `ignore/domino-ntf-copies.json`)
2. Bulk RT each copy (`CompareMode=import`), plus live `ias.nsf` / `ias_servers.nsf`, plus OpenNTF-ext `kyber_ref\rt_ext_*.nsf` from `ignore/openntf-ext-copies.json` when present
3. One-shot move of legacy root copies: `tools/migrate-rt-ntf-to-kyber-ref.ps1`

Faster subset: `-CuratedOnly` (10 apps below). Long runs: `tools/watch-roundtrip-progress.ps1` (**120 s** ticks).

| Curated source | NSF | Notes |
| --- | --- | --- |
| `notebook145.ntf` | `rt_notebook.nsf` | Notebook |
| `resrc145.ntf` | `rt_resource.nsf` | Resource Reservations |
| `discussion145.ntf` | `rt_discussion.nsf` | Discussion (XPages / customcontrol / theme) |
| `nntpdi50.ntf` | `rt_nntp.nsf` | NNTP (`designnote`) |
| `doclbw7.ntf` | `rt_doclibrary.nsf` | Doc Library |
| `dominoblog.ntf` | `rt_blog.nsf` | Blog (`navigator`) |
| live | `ias.nsf` | Infoware IAS (`webserviceconsumer`) |
| live | `ias_servers.nsf` | IAS Servers (`webservice*`) |
| `pernames.ntf` | `rt_pab.nsf` | PAB (`sharedcolumn`, `wiringproperties`) |
| `bookmark.ntf` | `rt_bookmark.nsf` | Bookmarks (`wiringproperties`) |

**OpenNTF / external rare-type samples** (not git; stay under `ignore/external-ntf/` + live `kyber_ref\rt_ext_*.nsf`):

| Live NSF | Fills (bulk export) |
| --- | --- |
| `rt_ext_sbtplayground.nsf` | `webcontent`, `javasource` |
| `rt_ext_webservice.nsf` | `jar`, `webserviceconsumer`, `javasource` |
| `rt_ext_xpages.nsf` | `compositecomponent` (+ composite app surface) |
| `rt_ext_XPagesExt.nsf` / `rt_ext_ToDo.nsf` / `rt_ext_doclib8xl.nsf` | broader XPages / doclib |

Sources and licenses: `ignore/external-ntf/SOURCES.txt`. Map/probe: `ignore/openntf-ext-copies.json`, `ignore/openntf-ext-type-probe.json`.

**OpenNTF probe-first** (not top-100 blind RT): `tools/openntf-probe-first.ps1` + catalog `ignore/openntf-probe-catalog.json`.

1. `-Download` — fetch GitHub/raw NSF candidates into `ignore/external-ntf/candidates/`
2. `-Probe` — `CreateFromTemplate` → `kyber_ref\rt_probe_<id>.nsf`, `GET /export` type histogram; write `ignore/openntf-probe-report.json`
3. `-Promote` — only rows with `promoteRecommended` (new type, rare type, or export error) → `kyber_ref\rt_ext_<id>.nsf` + update copies map

Optional `-RefreshCatalogFromGitHub` merges NSF/NTF blobs from the OpenNTF GitHub org into the catalog. Prefer 10–20 selected probes over popular-download sweeps; full RT stays on promoted `rt_ext_*` via `run-bulk-roundtrip-advanced.ps1`.

**Coverage notes**

- Every design type seen in Domino NTF + ias + OpenNTF-ext exports is one Kyber already models (typed CRUD and/or bulk). No unknown types found in that set.
- `applet` and `dataconnection`: typed CRUD via `/applets` / `/dataconnections` (defaults in JAR; smoke seeds `SmokeApplet` / `SmokeConnection` on `kybertest.nsf`). Recreate RT sample with `tools/seed-applet-dataconnection-nsf.ps1` → `kyber_ref\rt_seed_applet_dc.nsf` (in `openntf-ext-copies.json`). Bulk `/export` includes them as residual types (`appletresource` / `dataconnection` DXL roots — `hasExportableDxl` recognizes both). Still rare in shipped Domino/OpenNTF NTFs, so wild fill does not require them in every NTF.
- `dbicon` is a singleton (`GET`/`PUT /dbicon`); it is not a separate bulk type row (often appears as `image`).
- `designnote` has typed CRUD on `/designnotes` (list/get/put/delete) and still rides bulk `/export` under `_designnotes`.
- Mail `SignatureOption*` empty `<tablerow/>` is repaired by `TableDxlFix` (verified on `mail145` / `mailjrn` in live RT). Odd notes in shipped NTFs may still `importFailed` — keep them as regress signal; record outcomes under `ignore/roundtrip-bulk-*.json` / `ignore/roundtrip-all-domino-ntf-*.log`.
- Full AllDominoNtf + OpenNTF-ext pass3 (**108** NSF, **2026-11-02**, `CompareMode=import`): `failedOrImportIssues=5/108` (historical log `ignore/roundtrip-all-domino-ntf-3.log`). Follow-ups (Kyber-side **verified green** on later per-NSF re-smoke):
  - `rt_ext_sbtplayground` form `GlobalOptions` tablerow+`compositedata` **6922** → `TableDxlFix` on **form/page** (`prepareIncomingWrapsOrphanCompositedataInTablerow`); re-smoke `importFailed=0`.
  - `gadgetSnippets.js` / `profileNoPhoto-118px.png`: Domino DXLExporter returns **named shells with no payload** (or unimportable image shell). Bulk export omits them in `skipped[]` (`HOLLOW_DXL_SKIP`) — **source NSF unchanged**; hollow check on `scriptlibrary` / `imageresource` (`HollowDxlExportTest`). Re-smoke: sbtplayground / XPagesExt `importFailed=0` with fewer `sourceElements`.
  - `rt_ntf_teamrm145` PUT `/import` **408** → smoke retries 408/502/503; bulk runner default `-MaxElementsPerChunk 75` (re-smoke `importFailed=0`, 2976 elements).
  - `rt_ntf_cppfbws` export **0x1b38** (hidden design) and `rt_ntf_events4` **0x1b7a** (inconsistent data) — Domino/template; **not a Kyber DXL fix**. `tools/run-bulk-roundtrip-advanced.ps1` skips them by default (`-IncludeBrokenDominoNtf` to force).

### Presence baseline (0.26.13, 2026-12-17)

Full corpus with `CompareMode=presence` (second export + type|name key match): **110** NSF (Domino-broken skipped), summary in `ignore/roundtrip-bulk-summary.json`, resume log `ignore/roundtrip-presence-0.26.13-resume.log`.

| Metric | Result |
| --- | --- |
| NSF | 110 |
| `importFailed` rows | **0** |
| NSF with raw `missing > 0` | **34** / 110 (76 with missing=0) |
| Large clean | `teamrm145` missing=0 matched=2961 (~31 min) |

**Triage (2026-12-17):** almost all large “path resource” gaps are **source duplicate titles**, not Kyber import loss.

| NSF | Raw missing | `dup_collapse` | `absent` (true gap) | Notes |
| --- | ---: | ---: | ---: | --- |
| `dominoblog` | 280 | 278 → **6** | 2 → **0** | **0.26.16:** file soft-name staging; remaining `missingDup` are exact-title pairs. |
| `pernames` | 89 | 89 | 0 | 279 `image` → 192 unique; 87 outline theme dup pairs. |
| `ias_servers` | 87 | 86 | 1 → **0** | **0.26.16:** skip empty `$ReplFormula` / `REPLFORMULA` class; outline-image dups remain informational. |
| `mail145` | 9 → **2** | 2 | 7 → **0** | **0.26.14/16 green:** alias + image soft-name + paren form/subform staging (`CREATE`). |
| `decsadm` / `dominodla` | — | — | paren views → **0** | **0.26.16:** `ParenSoftNameFix` + `CREATE` import for staged `(Name)`/`Name` pairs. |
| `dircat5` | — | 7 → **0** | Person hidewhen → **0** | **HideVariantFix:** Notes/Web hide pairs (`$fm*` / frameset / page) survive via clone+UNID replace. |

`smoke-dxl-roundtrip.ps1` now reports `missingAbsentCount` / `missingDupCount`. Bulk fail for presence uses **absent only**.

**missingDup policy:** default does **not** hard-fail (`-FailOnMissingDup` opt-in). Same-title pairs with distinct DXL bodies are staged by `SameTitleDupFix` (and hide siblings by `HideVariantFix`) so they should survive import. Remaining `missingDup` after that is informational. For `presence`/`full`, smoke **auto-baselines** against the previous `-OutJson` `missingDupCount` (regression = fail) unless `-SkipMissingDupBaseline`. Pass an explicit `-MissingDupBaselineJson` to pin a known-good file. Bulk runner forwards `-FailOnMissingDup` / `-SkipMissingDupBaseline` / `-MissingDupBaselineJson`; `-MissingDupBaselineDir` picks `roundtrip-bulk-<nsf>.json` per NSF. Lab seed copies of the 111-NSF presence JSON live under `lab/missingdup-baseline/` (18 NSF / 38 same-title collapses on 2026-12-18); bulk uses that directory when `-MissingDupBaselineDir` is omitted.

**mail145 presence complete (0.26.14):** `missingAbsentCount=0`, `importFailed=0` (`ignore/roundtrip-bulk-rt_ntf_mail145-0.26.14.json`). `AliasCollisionFix` (all `\|` tokens + NSF claims) + `ImageSoftNameFix` (underscore/case soft titles).

**Presence complete (0.26.17 deep re-run, 2026-12-17):** full corpus **111** NSF — Domino NTF copies + IAS + OpenNTF `rt_ext_*` (incl. `TodoBootstrap4`) + seed. Log: `ignore/roundtrip-presence-deep-0.26.17.log`.

| Metric | Result |
| --- | --- |
| NSF | **111** (2 Domino-broken skipped) |
| `importFailed` | **0** |
| `missingAbsent` | **0** on every DONE line |
| `missingDup` | informational only (e.g. `pernames` 89 outline-theme pairs) |
| Real frameset `assertFail` strings | **0** in this pass |

**Full complete (lab JAR `508D7730`, 2026-12-20):** same **111** NSF corpus, `CompareMode=full`. Summary: `ignore/roundtrip-full-111-508D7730-restart-summary.json`. Dedicated iwaredir: `ignore/roundtrip-full-iwaredir-restart.json` (`1885/1885` identical).

| Metric | Result |
| --- | --- |
| NSF | **111** (2 Domino-broken skipped) |
| `importFailed` | **0** |
| `missingAbsent` | **0** |
| `dxl_changed` | **0** |
| `assertFail` | **0** |
| `missingDup` | **0** |

**Release bar (working definition)**

1. **Must:** `importFailed=0` on the default corpus (excluding Domino-broken). **Met.**
2. **Presence KPI:** `missingAbsentCount=0` (unique type\|name gone after RT). **Met on 0.26.17 and again on the 2026-12-20 full corpus.** `missingDupCount` stays informational by default (`-FailOnMissingDup` opt-in). Same-title copies with distinct DXL now survive via `HideVariantFix` / `SameTitleDupFix`; the 2026-12-20 full corpus had `missingDup=0`.
3. **Frameset size assert:** `FramesetDxlFix` sets JNX orientation from DXL `columns`/`rows`, re-applies sizes, and re-UPSERTs after sign. Smoke matches each source frameset to the target sibling with the **same title and `hide=`** (`GET /framesets` + `GET /lookup?unid=`). `CompareMode=full` hard-fails on residual `assertFail`.
4. **`CompareMode=full` / `dxlIdentical`:** normalized DXL identity via `tools/Normalize-Dxl.ps1` (kept in sync with `DesignDiff.normalizeForDiff`). **HCL JNX/KEEP has no normalize-for-diff API** — Kyber owns the strip list, informed by [OpenNTF Swiper `DXLClean.xsl`](https://github.com/camac/Swiper) (Apache-2.0) and HCL CompareDBs export options (hide sign bit / fromtemplate / signatures / UNIDs). Also strips RT rewrite noise (`readingorder`-only `<run>` unwrap, empty `pardef` injection, table `leftmargin='0'`, view default chrome, `actionbuttonstyle bgcolor='system'`, empty open/close↔self-close e.g. `actionbarstyle`, LotusScript identifier case + `stmt : stmt`↔newline outside `"…"`/`{…}`/`|…|`, font `familyid`/`pitch`, `$FormulaClass`/`$Form_RepId` items, `hide='v3 v4strict'`, safe `REM {DNT Begin/End};` strip, pale-cyan `#d0fff7`→`#e0ffff`, designer blue `#0066b3`→`#0060a0`, empty `lotusscript`/`popuptext`, `sectiontitle pardef=` drop, `tablecolumn`/`tablecell` chrome + `doclink` unwrap, `keeptogether`/`keepwithnext`, orphan `<border/>`, soft-identity `alias` drops, empty `compositedata`/`javaresource`, opaque `compositedata`/`rawitemdata`/`javaresource`, keywords default `columns='1'`, non-roundtrippable web Java-in-`javascript`, `$…_O` script-object items, attr reorder, …). Export uses `DxlExportOptions` (`setOutputDoctype(false)`, `setOutputXmlDecl(false)`, omit compile/signer items) to reduce header noise at the source — still not a substitute for post-RT normalize. Frameset and ACL DXL identity are compared after normalize. ACL identity uses JNX replace, create-flag restore, `maxinternetaccess`, `adminservermaymodify`, and ROUND_TRIP `aclentry` name sort. Full smoke **hard-fails** on `dxl_changed>0`.

**Soft-identity lessons (0.26.14–0.26.17):** Domino collapses notes that look distinct in Designer but share a soft key — shared `|` aliases, `(Name)`↔`Name`, or underscore/case image/file titles. Fixes stage under a unique name (often `CREATE`), then rename in-place via `$TITLE` / `setTitle` so both survive. Same title with **different** Notes/Web/Mobile hide flags is handled by `HideVariantFix` (`copyToDatabase` + UNID `REPLACE`). Same exact title with the **same** hide flags is handled by `SameTitleDupFix` the same way, including copies whose DXL bodies differ. Pipeline order: Alias → Image → Paren → Hide → SameTitle. Multi-fix: Alias must not reintroduce a dropped token as `alias=name` when `name` was the collision; Hide must not restore a shared alias onto the cloned sibling. Chunked import needs NSF `claimsFrom` so later chunks do not overwrite earlier notes.

**OpenNTF probe-first (same day):** GitHub catalog refresh → download/probe → promote only on new/rare signal. Promoted `rt_ext_TodoBootstrap4` (`rare:theme`); presence green. `webdavconfig` probed (no promote; presence green on probe NSF). `xpagesFusion` skipped — Domino cannot open the GitHub raw NSF. Tooling: `tools/openntf-probe-first.ps1` (safe JSON array read/write; strict promoteRecommended; scalar `nsfPath` for VBS).

Fast corpus: `tools/run-bulk-roundtrip-advanced.ps1 -CompareMode presence -SkipCompleted -SkipEnsure -SkipCertificateCheck` (adaptive import chunks; presence uses `GET /export?keysOnly=true` on the target). Deep re-verify: omit `-SkipCompleted`. Bulk aborts if REST is down at start, and treats leftover `-OutJson` (mtime before the child job, or wrong `compareMode`) as a fail so a mid-run REST drop cannot reuse yesterday's file.

Earlier stratified/per-element probe: `ignore/roundtrip-advanced-results.json`. Frameset size retest: `ignore/roundtrip-frameset-retest.json`.

## Testing

| Layer | What |
| --- | --- |
| Unit | `FramesetDxlFixTest`, `TableDxlFixTest`, `ViewDxlFixTest`, `FormulaDxlFixTest`, `HollowDxlExportTest`, `DxlImportFixesTest`, `AliasCollisionFixTest`, `ImageSoftNameFixTest`, `ParenSoftNameFixTest`, `PictureDxlFixTest`, `HideClientTest`, `HideSiblingsTest`, `HideVariantFixTest`, `SameTitleDupFixTest`, `ExactTitleDedupFixTest`, `DesignDiffTest` |
| Live (default) | `tools/smoke-dxl-roundtrip.ps1` — **bulk** `GET /export` → chunked `PUT /import` (fresh target); `-CompareMode import` (acceptance) / `presence` (re-export key match) / `full` (normalized DXL). Multi-app: `tools/run-bulk-roundtrip-advanced.ps1` (`-CompareMode`, `-SkipCompleted`). Long runs: `tools/watch-roundtrip-progress.ps1` (**120 s** default). |
| Broader smoke | `tools/smoke-kyber-api.ps1` still export/imports a full smoked NSF |

Do **not** use per-element HTTP for full-app fidelity — it is slow. Bulk import is the product round-trip path. Large NSFs are imported in ~3.5 MB chunks to avoid HTTP 413.

**Typed CRUD and special names:** Vert.x/KEEP returns **404** when `(…)` (and similar) appear **raw** in a path segment. Proper percent-encoding (`%28`/`%29`) works; `.NET`/`EscapeDataString` does **not** encode parentheses. Prefer **`GET|PUT|DELETE /named/{type}?nsfPath=&name=`** for those Domino titles (e.g. subform `(SignatureOption)`). Path `/…/{name}` remains fine for ordinary names.

**How to read the report:** `assert_fail` (frameset sizes, matched per title+`hide=`) fails the script in `CompareMode=full` (presence/import report it only). `importFailed` is a real import gap. For `presence`/`full`, prefer **`missingAbsent`** (type\|name gone) over raw `missing`; **`missingDup`** means the source exported the same key more than once and the target has fewer copies. `extra` often includes blank-chrome notes (`$MainFrameset`, `$DBIcon`, …) created with a new NSF. In `CompareMode=full`, **`dxl_changed` is a hard fail** after `Normalize-Dxl` (Domino rewrite noise should already be stripped).

**Alias collision:** Domino matches import by name or any alias token. Bulk import runs `AliasCollisionFix.prepareBatch` (all `\|` tokens + NSF claims for chunked imports) so shared aliases do not collapse notes (doclib8xl `MainFrameset*`; mail145 paren forms / `CalendarFS`). Smoke still flags `frameset_missing_after_import` if a name is absent after import.

## Adding a fix

1. Reproduce: export DXL, re-import, show which attribute/item is wrong.
2. Implement repair from the **incoming DXL** (or safe Domino API), not from another NSF.
3. Hook through `DxlImportFixes.afterImport` (or document an in-sign cleanup in the table above).
4. Extend `REGISTERED_FIXES` and this catalog.
5. Add parse/unit coverage and a check in `smoke-dxl-roundtrip.ps1`.
