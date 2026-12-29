# DDIC Builder for ADT

An Eclipse plug-in for ABAP Development Tools that creates ABAP Dictionary **domains** and **data elements**, and **SO10 standard texts** in any number of languages, in bulk from an Excel workbook. You fill in a sheet, press **Check** (reads the file and asks SAP what already exists, changes nothing), then **Create & Activate**. Every object is created, activated and then read back from the dictionary tables to confirm it is active.

Nothing is installed or configured in SAP. The plug-in uses the same ADT REST services Eclipse itself uses, through each ABAP project's existing logon (so your authorizations, transport rules and CSRF handling are ADT's).

- **Update site (Eclipse):** `https://reda-akherfi.github.io/ddicbuilder/`
- **Using it:** see [USER_GUIDE.md](USER_GUIDE.md)
- **Excel template:** in Eclipse, **Template…** in the view; or [`com.ddicbuilder.adt/templates/DDIC_Builder_Template.xlsx`](com.ddicbuilder.adt/templates/DDIC_Builder_Template.xlsx)

Separate from [Query Vault](https://github.com/reda-akherfi/queryvault) on purpose: Query Vault only reads, this one writes.

---

## What it sends to SAP

| Step | Call |
|---|---|
| Check | `POST /sap/bc/adt/datapreview/freestyle` (SQL console) on `DD01L`, `DD04L`, `TADIR`, `TDEVC`, `E070`: read-only |
| Create domain | `POST /sap/bc/adt/ddic/domains?corrNr=<TR>` with the full domain document (`application/vnd.sap.adt.domains.v2+xml`, falls back to `v1` on 406/415) |
| Create data element | `POST /sap/bc/adt/ddic/dataelements?corrNr=<TR>` (`dataelements.v2+xml`, falls back to `v1`) |
| Activate | `POST /sap/bc/adt/activation?method=activate&preauditRequested=true`, once for all domains, then once for all data elements |
| Verify | SQL on `DD01L` / `DD04L`: active version present and no inactive version left = **ACTIVE** |

Domains are always created first, because data elements may use them. Objects that already exist are **never changed** (status EXISTS).

### SO10 texts

ADT has no service for standard texts, so texts are saved by a **temporary helper class** that the plug-in creates in `$TMP`, runs once through ADT's console runner and deletes again:

| Step | Call |
|---|---|
| Check | SQL on `T002` (language), `TTXID` (text ID), `STXH` (existing texts, styles), `E070` (transport): read-only |
| Helper class | `POST /sap/bc/adt/oo/classes` (create in `$TMP`), lock + `PUT .../source/main` + unlock in one stateful session, activate |
| Backup (only for OVERWRITE) | the class reads the current version of each text to be replaced (`READ_TEXT`); the plug-in writes it to a backup workbook **before** anything is replaced |
| Save | `POST /sap/bc/adt/oo/classrun/ZCL_DDICB_SO10_xxxxxx`: per text `CONVERSION_EXIT_ISOLA_INPUT`, `CHECK_TEXT_AUTHORITY` (S_SCRP_TXT), `ENQUEUE_ESSSTXT`, `INIT_TEXT` or `READ_TEXT`, `SAVE_TEXT` (direct), `COMMIT WORK`, `DEQUEUE_ESSSTXT`, `READ_TEXT` again (sent back and compared line by line), and with a transport `R3TR TEXT TEXT,name,ID,L` on your task (`TR_APPEND_TO_COMM_OBJS_KEYS`) |
| Clean up | lock + `DELETE` of the helper class (also after errors) |
| Verify | SQL on `STXH` (and `E071`) |

The Excel text is converted to SAP's ITF format the way the SO10 editor does it: one `*` paragraph per line, wrapping at 72 with continuation lines, `&` `<` `,,` masked as `<(>&<)>` `<(><<)>` `<(>,,<)>`, `&SYMBOLS&` kept. See [USER_GUIDE.md](USER_GUIDE.md#so10-texts) for the rules and the expert ITF format. The generated helper source and SAP's answer are kept in the logs folder.

---

## How the repository is organised

| Folder | What it is |
|---|---|
| `com.ddicbuilder.adt/` | The plug-in: code (`src/…`), `plugin.xml` (view, command, Window menu entry), `templates/` (the Excel template), `icons/` |
| `com.ddicbuilder.adt.feature/` | The installable feature (`feature.xml`) |
| `com.ddicbuilder.site/` | The update site definition (`category.xml`) |
| `pom.xml` (+ one per folder) | Maven/Tycho build, same setup as Query Vault |
| `.github/workflows/build.yml` | Builds on every push to `main` and publishes the update site to GitHub Pages |
| `tools/` | `make_template.py` (regenerates the template with openpyxl), `make_test_so10.py` (SO10 test workbooks for a sandbox), `icon.py` |

### Code map (`com.ddicbuilder.adt/src/com/ddicbuilder/adt/`)

| Package | Classes |
|---|---|
| `adt` | `AdtBridge`: system discovery, logon, SQL, POST with any content type, by reflection, so no SAP jars are needed to build. `AdtHttp`: any request through the SDK's stateless or stateful system sessions (locks need a stateful one). `AdtClasses`: create / write / activate / run / delete a class. `AdtSystem`, `SqlTable`, `ResultParser` |
| `io` | `XlsxReader` / `XlsxWriter` (plain-JDK .xlsx, no Apache POI), `SpecReader` (sheets and columns by name), `RunLog` (JSON-lines log) |
| `model` | `Workbook`, `DomainSpec`, `DataElementSpec`, `TextSpec`, `PlanItem` (one object and its status) |
| `ddic` | `Validator` (file checks, fixed lengths, SE11-like output lengths), `DdicXml` (the ADT documents), `SqlChecks`, `Activation` (parses the activation answer), `Builder` (check → create → activate → verify, without UI) |
| `text` | SO10: `ItfConverter` (Excel text ↔ ITF lines), `TextValidator`, `TextChecks` (SQL), `So10Abap` (helper class source), `So10Output` (its answer), `So10Runner` (backup → save → verify), `So10Export` |
| `ui` | `DdicBuilderView`, `XmlDialog`, `ExportDialog`, `AdtTextOps`, `OpenViewHandler` |

---

## Development cycle

1. Edit the code, commit and push to `main`.
2. Under **Actions** on GitHub, wait for the green check (2–3 minutes).
3. In ADT Eclipse: **Help > Install New Software…**, pick the *DDIC Builder* site, install the update, restart.

Every build is stamped `1.1.0.vYYYYMMDD-HHMM`, so it is always newer than the last one.

**First time only:** in the GitHub repository, **Settings > Pages > Build and deployment > Source: GitHub Actions**. Then re-run the workflow (Actions > the last run > Re-run all jobs).

---

## Credits

The layout of the domain and data element documents, the media-type fallback and the activation flow follow the MIT-licensed [vibing-steampunk](https://github.com/oisee/vibing-steampunk) project (`pkg/adt/ddic_domain_dtel.go`). This plug-in is an independent Java implementation. The ADT SDK session classes (`AdtSystemSessionFactory`, stateful sessions, `sendRequest`) are used as in the Apache-licensed [openadt](https://github.com/abapify/openadt) project. The SO10 masking rules follow SAP KBAs 2014034 and 2863636 and the TLINE/TDFORMAT documentation.
