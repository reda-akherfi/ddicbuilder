# DDIC Builder: user guide

## Install

1. In ADT Eclipse: **Help > Install New Software… > Add…**, name `DDIC Builder`, location `https://reda-akherfi.github.io/ddicbuilder/`.
2. Tick **DDIC Builder for ADT**, Next, accept, Finish, restart Eclipse.
3. Open the view: **Window > DDIC Builder** (or Window > Show View > Other… > DDIC Builder).

## The workbook

Press **Template…** to save a ready workbook and open it in Excel. Sheets and columns are found by **name**: order doesn't matter, extra columns and sheets are ignored, the header row may have notes above it. A row whose Name is empty or starts with `#` is skipped.

### Settings

| Setting | Meaning |
|---|---|
| System | e.g. `ACA/900`. The plug-in refuses to run the file on another system. Empty = any. |
| Package | Default package. `$TMP` = local (no transport). |
| Transport | Request number, e.g. `ACAK900123`. Required for any package not starting with `$`. |
| Language | Original language of the texts, two letters (`EN`). |
| IfExists | `SKIP` (existing objects are never changed). |

### Domains

| Column | Required | Notes |
|---|---|---|
| Name | yes | Z*, Y* or /namespace/, max 30 |
| Description | yes | max 60 |
| DataType | yes | CHAR, NUMC, DEC, CURR, QUAN, CUKY, UNIT, DATS, TIMS, INT1/2/4/8, FLTP, LANG, CLNT, RAW, STRING, SSTRING, RAWSTRING… |
| Length | for variable types | DATS, TIMS, INT4, CUKY, LANG… get their fixed length automatically |
| Decimals | DEC/CURR/QUAN | max 14 and not more than Length |
| OutputLength | no | empty = what SE11 proposes (DEC 13,2 signed → 18) |
| Lowercase | no | `X` = lower case allowed (CHAR) |
| Signed | no | `X` = negative values (numeric types) |
| ConversionExit | no | e.g. `ALPHA` |
| ValueTable | no | a table name |
| Package, Transport | no | override Settings for this row |

### FixedValues

One row per value: **Domain** (must be on the Domains sheet), **Low**, optional **High** (interval), **Text** (max 60). Values are upper-cased unless the domain has Lowercase.

### DataElements

| Column | Notes |
|---|---|
| Name, Description | as for domains |
| Domain | a domain from the Domains sheet **or** one that exists in SAP (e.g. `MATNR`) |
| DataType, Length, Decimals | instead of Domain: a predefined type (e.g. `CHAR` 40, `DATS`) |
| ShortLabel / MediumLabel / LongLabel / HeadingLabel | max 10 / 20 / 40 / 55 |
| SearchHelp, ParameterID | optional |
| ChangeDocument | `X` = change document |
| Package, Transport | override Settings for this row |

### SO10 texts

Sheet **Texts**, one row per text **and language**. SO10 texts belong to **one client** (the client of your ABAP project) and SO10 never puts them on a transport by itself.

| Column | Required | Notes |
|---|---|---|
| Name | yes | max 70; letters, digits and `_ - / .` only (no blanks or commas: the name is part of the transport key). Written in upper case, as SO10 does |
| Language | yes | **two-letter ISO code**: EN, FR, DE, ES... (not SAP's one-letter key: `E` is refused with a hint). The conversion to SAP's key is done in SAP |
| Title | no | max 70. With OVERWRITE, an empty Title keeps the existing one |
| Text | yes | the text, see below |
| TextID | no | default Settings > TextID (ST) |
| IfExists | no | SKIP (default) or OVERWRITE |
| Format | no | PLAIN (default) or ITF |
| Part | no | for a text spread over several rows: same Name+Language, numbered 1, 2, 3... (joined with a line break). Without Part numbers a repeated Name+Language is an error, never merged silently |
| Style, Paragraph | no | SE72 style, and a paragraph format of that style for PLAIN lines (default `*`) |
| LineBreak | no | PARAGRAPH (default) or NEWLINE |
| Symbols | no | AUTO (default) or LITERAL |
| Transport | no | transport for this text; default Settings > TextTransport, then Settings > Transport |

The Settings sheet has the defaults for all these columns: `TextID`, `TextIfExists`, `TextFormat`, `TextLineBreak`, `TextSymbols`, `TextParagraph`, `TextStyle`, `TextLineWidth` (72), `TextTransport`.

#### How the text is stored (PLAIN format)

SO10 stores a text as lines in SAP's ITF format: a **tag** (paragraph format) and up to 132 characters. The plug-in produces exactly what the SO10 editor produces when you type the same text:

| You type in the cell | Stored as | Why |
|---|---|---|
| a line (Alt+Enter ends it) | a new paragraph, tag `*` | Enter in SO10 starts a `*` paragraph. With LineBreak NEWLINE the following lines get `/` (line feed in the same paragraph), e.g. for address blocks |
| an empty line | an empty `*` paragraph | keeps the blank line |
| a line longer than 72 | broken at a blank; the rest on lines with a **blank tag** | SAPscript joins those with one blank, which is how SO10 itself wraps |
| a word longer than 72 (URL) | continued on a line with tag `=` | `=` joins with no blank |
| `&` | `<(>&<)>` | `&` starts a symbol in SAPscript; SO10 masks a typed `&` this way |
| `<` | `<(><<)>` | `<` starts a character format (`<B>`); SO10 masks it |
| `,,` (two or more commas) | `<(>,,<)>` | `,,` is a tab in SAPscript |
| `&VBDKR-VBELN&`, `&SY-DATUM&`... | unchanged | kept as a **symbol** (Symbols AUTO). With Symbols LITERAL it is masked and prints as typed |
| tab, non-breaking space | a blank (warning) | |
| trailing blanks, empty lines at start/end | removed (warning) | SAP would drop trailing blanks anyway |
| emoji, control characters | refused | SAPscript can't store or print them |
| an empty text | refused | `SAVE_TEXT` with no lines **deletes** the text in SAP |

Masked sequences and symbols are never split over two lines. Double-click a row to see the exact lines and how they read.

**Adobe forms:** an *Include Text* node prints the text with the masks removed. A symbol in the text must exist in the form context, or the form fails, so prefer Symbols LITERAL unless the form provides those fields. Paragraphs (`*`) and line feeds (`/`) both start a new line; spacing between paragraphs comes from the form's paragraph settings.

#### Expert format: ITF

With Format **ITF**, each line of the cell is `tag|content` and is stored exactly as written, with no masking or wrapping (max 132 characters per line). Use it for SAPscript commands and formats:

```
/*|Comment, not printed
*|Dear <B>customer</>,
/:|INCLUDE ZFI_FOOTER OBJECT TEXT ID ST LANGUAGE EN
*|More text,
 |continued on the same paragraph (blank tag)
```

Export SO10… writes texts in this format, so an exported workbook can be run again without any loss.

#### Existing texts, backups, transports

* **SKIP** (default): an existing text (same name, ID, language) is shown as EXISTS, with who changed it last and when, and left alone.
* **OVERWRITE**: Create asks a second time, listing the texts. Before anything is replaced, their current versions are read and written to `…_SO10_backup.xlsx` in the logs folder. That workbook is set to OVERWRITE and ITF, so running it puts the old versions back. A text whose backup fails is **not** replaced.
* **Transport**: the plug-in adds `R3TR TEXT TEXT,<name>,<ID>,<language key>` to **your task** in that request (you must have a task in it; otherwise the text is saved and you get a warning). A new task is *unclassified* and refuses objects (TK 127); the plug-in classifies it first, as SE09 does when the first object goes in: development/correction on a workbench request, customizing task on a customizing request. E071 is checked afterwards.
* Each text is locked while it is written (a text open in SO10 by someone else is reported as LOCKED), and the plug-in needs SO10 change authorization (S_SCRP_TXT) as usual.

#### The helper class

ADT has no service for standard texts, so the texts are written by a short-lived class `ZCL_DDICB_SO10_xxxxxx` that the plug-in creates in `$TMP`, runs once and deletes, even after an error. Its source and SAP's answer are kept in the logs folder. If it ever can't be deleted, the plug-in says so: delete it in Project Explorer > Local Objects ($TMP) > Source Code Library > Classes.

After the run, each text is read back and compared line by line with what was sent (status SAVED or UPDATED, "read back identical"), and STXH is checked by SQL, so a run that stops halfway still shows which texts were saved.

#### Export SO10…

Reads existing texts (name pattern with `*`, text ID, optionally one language; at most 500) into a workbook in the plug-in's format: Format ITF, plus a readable column. Nothing is changed in SAP. Useful to see how SAP stores a text, to edit texts in Excel, or to copy them to another client or system (fill in System and run it there).

## A run

1. Pick the **System** (the open ABAP projects; Refresh after opening one) and the **Excel file**.
2. **1. Check**: validates the file and asks SAP which objects exist, whether the packages and transport exist and whether the transport is still modifiable. Nothing is changed. Every row gets a status:
   - **READY**: will be created (a text marked OVERWRITE that exists: will be replaced). **EXISTS**: already in SAP, left alone. **INVALID**: error in the row (see Message). **BLOCKED**: depends on something that can't be created (e.g. its domain).
3. Double-click a row to see its messages and the exact XML that will be sent.
4. **2. Create & Activate** (enabled when the check found no file problems and at least one READY row). Confirms the system, counts and package/transport first. Then: domains → activate → data elements → activate → verify.
   - **ACTIVE**: done. **INACTIVE**: created but not active: open it in Eclipse and press Ctrl+F3 to see SAP's reason. **FAILED**: SAP refused it (the message is SAP's).
   - SO10 texts: **SAVED** (new) or **UPDATED** (replaced), each read back and compared with what was sent.
5. **Copy Table** copies all rows as tab-separated text (paste into Excel, or into a chat). **Logs Folder** opens `%USERPROFILE%\DDICBuilder\logs`, one `.jsonl` file per run.

If you edit the Excel file or change the system after a check, check again: Create is disabled until you do.

## Trying it safely (academy system ACA/900)

1. Template… → keep the examples (`ZDB_*`, package `$TMP`, System `ACA/900`).
2. Check: the examples should all be READY, except any `ZDB_*` someone already created (EXISTS). `ZDB_MATERIAL` uses the standard domain `MATNR` and should be READY too.
3. Create & Activate. Then verify in Eclipse (Ctrl+Shift+A, `ZDB_STATUS`) or with SQL:
   ```
   SELECT domname, as4local, datatype, leng, decimals FROM dd01l WHERE domname LIKE 'ZDB%'
   ```
4. Clean up: in Project Explorer, `$TMP` (Local Objects) → select the ZDB_* objects → Delete (data elements first, then domains).
5. Then try a transportable package with a modifiable transport of your own.

## Trying SO10 texts safely (ACA/900)

Two test workbooks (made by `tools/make_test_so10.py`) use only names `ZDB_RAK_SO10_*`:

1. `DDIC_Builder_Test_SO10_RAK_1_create.xlsx`: 11 texts in EN/FR/DE covering special characters, symbols, long lines, line feeds, ITF, parts and blanks, plus 5 rows that are wrong on purpose (INVALID). Check, then Create.
2. `DDIC_Builder_Test_SO10_RAK_2_overwrite.xlsx`: replaces two of them (backup first), adds a Spanish version, and shows SKIP on an existing text.

Verify with SQL (STXH holds the headers; the lines themselves are compressed in STXL, so use SO10 or Export SO10… to see them):

```
SELECT tdname, tdid, tdspras, tdtitle, tdluser, tdldate, tdtxtlines FROM stxh WHERE tdobject = 'TEXT' AND tdname LIKE 'ZDB_RAK_SO10%'
```

## Limits

- Domains and data elements: created only; existing ones are never changed or deleted.
- Domains and data elements only (no tables or structures).
- Domain and data element texts are created in the Language from Settings only (no translations). SO10 texts: any language, one row per language.
- SO10 texts: object TEXT only (standard texts), at most 500 per export.
