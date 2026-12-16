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

## A run

1. Pick the **System** (the open ABAP projects; Refresh after opening one) and the **Excel file**.
2. **1. Check**: validates the file and asks SAP which objects exist, whether the packages and transport exist and whether the transport is still modifiable. Nothing is changed. Every row gets a status:
   - **READY**: will be created. **EXISTS**: already in SAP, left alone. **INVALID**: error in the row (see Message). **BLOCKED**: depends on something that can't be created (e.g. its domain).
3. Double-click a row to see its messages and the exact XML that will be sent.
4. **2. Create & Activate** (enabled when the check found no file problems and at least one READY row). Confirms the system, counts and package/transport first. Then: domains → activate → data elements → activate → verify.
   - **ACTIVE**: done. **INACTIVE**: created but not active: open it in Eclipse and press Ctrl+F3 to see SAP's reason. **FAILED**: SAP refused it (the message is SAP's).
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

## Limits (version 1)

- Creates only; never changes or deletes existing objects.
- Domains and data elements only (no tables or structures).
- Texts are created in the Language from Settings only (no translations).
