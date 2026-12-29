import sys
from openpyxl import Workbook
from openpyxl.styles import Font, PatternFill, Alignment
from openpyxl.worksheet.datavalidation import DataValidation
from openpyxl.utils import get_column_letter

out = sys.argv[1]
N = None
# Example SO10 texts: safe ZDB_ names, every case worth seeing once
TEXT_ROWS = [
    ["ZDB_TEXT_GREETING", "EN", "Letter greeting", "Dear customer,\n\nThank you for your order.", N, N, N, N, N, N, N, N, N],
    ["ZDB_TEXT_GREETING", "FR", "Formule d'appel", "Chère cliente, cher client,\n\nMerci pour votre commande.", N, N, N, N, N, N, N, N, N],
    ["ZDB_TEXT_FOOTER", "EN", "Footer with special characters",
     "Smith & Sons Ltd - prices < 100 EUR are payable within 30 days, net.\nInvoice &VBDKR-VBELN& of &VBDKR-FKDAT&.", N, N, N, N, N, N, N, N, N],
]
wb = Workbook()
HEAD = PatternFill("solid", fgColor="1F4E78")
HFONT = Font(bold=True, color="FFFFFF")
NOTE = Font(italic=True, color="666666")

def sheet(ws, headers, rows, widths, notes=None):
    ws.append(headers)
    for c in range(1, len(headers) + 1):
        cell = ws.cell(row=1, column=c)
        cell.fill = HEAD; cell.font = HFONT
        cell.alignment = Alignment(vertical="center")
    for r in rows:
        ws.append(r)
    for i, w in enumerate(widths, 1):
        ws.column_dimensions[get_column_letter(i)].width = w
    ws.freeze_panes = "B2"
    if notes:
        for i, n in enumerate(notes, 1):
            if n:
                ws.cell(row=1, column=i).comment = None

types = '"CHAR,NUMC,DEC,CURR,QUAN,CUKY,UNIT,DATS,TIMS,INT1,INT2,INT4,INT8,FLTP,LANG,CLNT,RAW,STRING,SSTRING,RAWSTRING,ACCP,PREC,UTCLONG,DATN,TIMN"'
flags = '"X,"'

ins = wb.active
ins.title = "Instructions"
lines = [
    "DDIC Builder: one workbook = one run. Sheets are found by name; columns by header (any order, extra columns ignored).",
    "",
    "Settings: System (the plug-in refuses another system; empty = any), Package ($TMP for local objects), Transport (needed for any package not starting with $), Language (EN).",
    "Domains: Name, Description and DataType are required; Length too unless the type fixes it (DATS, TIMS, INT4...).",
    "   OutputLength empty = what SE11 proposes. Lowercase / Signed: X = yes. ConversionExit e.g. ALPHA. Package/Transport override Settings for that row.",
    "FixedValues: one row per value: Domain (must be on the Domains sheet), Low, optional High (for an interval), Text (max 60).",
    "DataElements: Name, Description, then EITHER Domain (from the Domains sheet or one that exists in SAP) OR DataType+Length.",
    "   Labels: Short max 10, Medium max 20, Long max 40, Heading max 55 characters. ChangeDocument: X = yes.",
    "",
    "Texts (SO10 standard texts): one row per text and language: Name, Language (ISO: EN, FR, DE...), Title, Text. Type the text as in SO10:",
    "   each line of the cell (Alt+Enter) becomes a paragraph; long lines are wrapped at 72 like SO10 does; & < and ,, are stored the way SO10 stores them.",
    "   &SYMBOL& (e.g. &VBDKR-VBELN&) stays a SAPscript symbol (Symbols = LITERAL prints it as typed). Format ITF = expert mode: each line tag|content.",
    "   IfExists SKIP (default) leaves existing texts alone; OVERWRITE replaces them after saving a backup workbook. A long text can span rows: same Name+Language, Part 1, 2, 3...",
    "   Texts are client-specific and SO10 never records them on a transport: give TextTransport (or Transport) to add R3TR TEXT entries automatically.",
    "",
    "A row whose Name is empty or starts with # is skipped. Domains and data elements that already exist are never changed.",
    "Order of a run: check file -> check SAP (exists? package? transport?) -> create domains -> activate -> create data elements -> activate -> verify in DD01L/DD04L.",
    "The examples use the prefix ZDB_ and package $TMP: safe to try in a sandbox. Replace them with your own objects.",
]
for l in lines:
    ins.append([l])
ins.column_dimensions["A"].width = 160
ins["A1"].font = Font(bold=True, size=12)

st = wb.create_sheet("Settings")
sheet(st, ["Setting", "Value", "Notes"], [
    ["System", "ACA/900", "SID/client as Eclipse shows it. The plug-in will not run this file on another system. Empty = any system."],
    ["Package", "$TMP", "Default package for every row. $TMP = local, not transportable."],
    ["Transport", "", "Transport request, e.g. ACAK900123. Required for packages that do not start with $."],
    ["Language", "EN", "Original language of domain and data element texts, two-letter ISO code. (SO10 texts: Language column of the Texts sheet.)"],
    ["IfExists", "SKIP", "Domains and data elements that already exist are skipped (only option)."],
    ["TextID", "ST", "SO10 texts: text ID when the row has none (ST = standard text)."],
    ["TextIfExists", "SKIP", "SO10 texts that already exist: SKIP (leave alone) or OVERWRITE (replace; a backup workbook is written first)."],
    ["TextFormat", "PLAIN", "PLAIN: type the text as in SO10. ITF: each line is tag|content, stored exactly (commands, <B> formats...)."],
    ["TextLineBreak", "PARAGRAPH", "PLAIN texts: each line of the cell becomes a new paragraph (*), like Enter in SO10. NEWLINE: a line feed (/) instead."],
    ["TextSymbols", "AUTO", "AUTO: &NAME& stays a SAPscript symbol, any other & is printed. LITERAL: every & is printed as typed."],
    ["TextParagraph", "*", "Paragraph format of PLAIN lines: * (default) or one of the style's (e.g. AS, with TextStyle)."],
    ["TextStyle", "", "SE72 style for the texts, or empty."],
    ["TextLineWidth", "72", "Line width of the stored lines (SO10 editor: 72)."],
    ["TextTransport", "", "Transport for the texts (their R3TR TEXT entries are added to your task). Empty = Transport above."],
], [16, 22, 120])
st.freeze_panes = "A2"

dm = wb.create_sheet("Domains")
dh = ["Name", "Description", "DataType", "Length", "Decimals", "OutputLength", "Lowercase", "Signed",
      "ConversionExit", "ValueTable", "Package", "Transport"]
sheet(dm, dh, [
    ["ZDB_STATUS", "Processing status", "CHAR", 1, None, None, None, None, None, None, None, None],
    ["ZDB_AMOUNT", "Amount with two decimals", "DEC", 13, 2, None, None, "X", None, None, None, None],
    ["ZDB_DOCNO", "Document number", "CHAR", 10, None, None, None, None, "ALPHA", None, None, None],
    ["ZDB_REMARK", "Free-text remark", "CHAR", 80, None, None, "X", None, None, None, None, None],
], [32, 40, 11, 8, 9, 13, 10, 8, 15, 18, 14, 14])

fv = wb.create_sheet("FixedValues")
sheet(fv, ["Domain", "Low", "High", "Text"], [
    ["ZDB_STATUS", "N", None, "New"],
    ["ZDB_STATUS", "P", None, "In process"],
    ["ZDB_STATUS", "D", None, "Done"],
], [32, 14, 14, 60])

de = wb.create_sheet("DataElements")
eh = ["Name", "Description", "Domain", "DataType", "Length", "Decimals", "ShortLabel", "MediumLabel",
      "LongLabel", "HeadingLabel", "SearchHelp", "ParameterID", "ChangeDocument", "Package", "Transport"]
sheet(de, eh, [
    ["ZDB_STATUS", "Processing status", "ZDB_STATUS", None, None, None, "Status", "Status", "Processing status", "Status", None, None, None, None, None],
    ["ZDB_AMOUNT", "Amount with two decimals", "ZDB_AMOUNT", None, None, None, "Amount", "Amount", "Amount", "Amount", None, None, None, None, None],
    ["ZDB_DOCNO", "Document number", "ZDB_DOCNO", None, None, None, "Doc. no.", "Document no.", "Document number", "Document number", None, None, None, None, None],
    ["ZDB_REMARK", "Free-text remark", "ZDB_REMARK", None, None, None, "Remark", "Remark", "Remark", "Remark", None, None, None, None, None],
    ["ZDB_CREATED_ON", "Created on", None, "DATS", None, None, "Created", "Created on", "Created on", "Created on", None, None, None, None, None],
    ["ZDB_NOTE", "Short note (built-in type)", None, "CHAR", 40, None, "Note", "Note", "Note", "Note", None, None, None, None, None],
    ["ZDB_MATERIAL", "Material (uses standard domain MATNR)", "MATNR", None, None, None, "Material", "Material", "Material", "Material", None, None, None, None, None],
], [32, 40, 20, 11, 8, 9, 12, 20, 40, 40, 14, 12, 15, 14, 14])

tx = wb.create_sheet("Texts")
sheet(tx, ["Name", "Language", "Title", "Text", "TextID", "IfExists", "Format", "Part", "Style", "Paragraph", "LineBreak", "Symbols", "Transport"],
      TEXT_ROWS, [30, 10, 34, 90, 8, 11, 9, 6, 9, 10, 11, 10, 14])
for row in tx.iter_rows(min_row=2, min_col=4, max_col=4):
    for c in row:
        c.alignment = Alignment(wrap_text=True, vertical="top")
for c, values in (("B", '"EN,FR,DE,ES,IT,NL,PT"'), ("F", '"SKIP,OVERWRITE"'), ("G", '"PLAIN,ITF"'), ("K", '"PARAGRAPH,NEWLINE"'), ("L", '"AUTO,LITERAL"')):
    dv = DataValidation(type="list", formula1=values, allow_blank=True, showErrorMessage=False)
    tx.add_data_validation(dv); dv.add(f"{c}2:{c}2000")

for ws, col in ((dm, "C"), (de, "D")):
    dv = DataValidation(type="list", formula1=types, allow_blank=True, showErrorMessage=False)
    ws.add_data_validation(dv); dv.add(f"{col}2:{col}2000")
for ws, cols in ((dm, ["G", "H"]), (de, ["M"])):
    for c in cols:
        dv = DataValidation(type="list", formula1=flags, allow_blank=True)
        ws.add_data_validation(dv); dv.add(f"{c}2:{c}2000")

wb.active = 1
wb.save(out)
print("saved", out)
