"""Test workbooks for SO10 texts in a sandbox (ACA/900): run 1 creates, run 2 replaces (with backup).
All names start with ZDB_RAK_SO10_ so nothing collides with other people's texts."""
import sys
from openpyxl import Workbook
from openpyxl.styles import Font, PatternFill, Alignment
from openpyxl.utils import get_column_letter

HEAD = PatternFill("solid", fgColor="1F4E78")
HFONT = Font(bold=True, color="FFFFFF")
N = None
COLS = ["Name", "Language", "Title", "Text", "TextID", "IfExists", "Format", "Part", "Style", "Paragraph", "LineBreak", "Symbols", "Transport", "What it tests"]
WIDTHS = [30, 10, 30, 80, 7, 11, 8, 6, 7, 10, 11, 9, 13, 60]

def book(path, settings, rows, notes):
    wb = Workbook()
    ins = wb.active
    ins.title = "Instructions"
    for l in notes:
        ins.append([l])
    ins.column_dimensions["A"].width = 150
    ins["A1"].font = Font(bold=True, size=12)
    st = wb.create_sheet("Settings")
    st.append(["Setting", "Value", "Notes"])
    for r in settings:
        st.append(r)
    for i, w in enumerate([16, 22, 100], 1):
        st.column_dimensions[get_column_letter(i)].width = w
    tx = wb.create_sheet("Texts")
    tx.append(COLS)
    for r in rows:
        tx.append(r)
    for ws in (st, tx):
        for c in ws[1]:
            c.fill = HEAD; c.font = HFONT
        ws.freeze_panes = "A2"
    for i, w in enumerate(WIDTHS, 1):
        tx.column_dimensions[get_column_letter(i)].width = w
    for row in tx.iter_rows(min_row=2):
        for c in row:
            c.alignment = Alignment(wrap_text=True, vertical="top")
    wb.active = 2
    wb.save(path)
    print("saved", path)

def t(name, lang, title, text, what, ifexists=N, fmt=N, part=N, linebreak=N, symbols=N):
    return [name, lang, title, text, N, ifexists, fmt, part, N, N, linebreak, symbols, N, what]

long_fr = ("Nous vous informons que le prélèvement SEPA correspondant à votre facture sera effectué à l'échéance "
           "indiquée ci-dessous, conformément au mandat que vous avez signé. Merci de vérifier que votre compte est "
           "suffisamment approvisionné à cette date. Pour toute question : https://www.example.com/clients/aide/prelevements-sepa/questions-frequentes/index.html")

run1 = [
    t("ZDB_RAK_SO10_GREET", "EN", "Greeting (EN)", "Dear customer,\n\nThank you for your order.\nKind regards", "Same text in 3 languages; an empty line between paragraphs."),
    t("ZDB_RAK_SO10_GREET", "FR", "Salutation (FR)", "Chère cliente, cher client,\n\nMerci pour votre commande.\nCordialement", "French accents (é, è, à, ç)."),
    t("ZDB_RAK_SO10_GREET", "DE", "Anrede (DE)", "Sehr geehrte Kundin, sehr geehrter Kunde,\n\nvielen Dank für Ihre Bestellung.\nMit freundlichen Grüßen", "German umlauts and ß."),
    t("ZDB_RAK_SO10_SPECIAL", "EN", "Special characters",
      "R&D costs < 5% > 2%, A,,B and A,,,B, Smith & Co.\n\"Double\" 'single' `back` | pipe {braces} \\ backslash / slash # hash ~ tilde * star = equals\nAmount: 1.234,56 € - 100 $ - £ 20 - © ® ™ ° ± µ § ¶",
      "& < and ,, are masked like SO10 does (<(>&<)>, <(><<)>, <(>,,<)>); everything else is stored as typed."),
    t("ZDB_RAK_SO10_SYMBOLS", "EN", "SAPscript symbols kept", "Invoice &VBDKR-VBELN& of &VBDKR-FKDAT&, printed on &SY-DATUM&.\nR&D stays text.",
      "Symbols AUTO: &NAME& stays a symbol (warning shown), the lone & of R&D is masked."),
    t("ZDB_RAK_SO10_LITERAL", "EN", "Symbols printed as typed", "Invoice &VBDKR-VBELN& of &VBDKR-FKDAT&.",
      "Symbols LITERAL: every & is masked, so the names print exactly as typed.", symbols="LITERAL"),
    t("ZDB_RAK_SO10_LONG", "FR", "Long paragraph and URL", long_fr,
      "Wrapped at 72 like SO10 (continuation lines with blank tag); the long URL continues with = (no blank)."),
    t("ZDB_RAK_SO10_ADDRESS", "EN", "Address block (line feeds)", "Lacoste Operations\n12 Rue de Test\n75001 Paris\nFrance",
      "LineBreak NEWLINE: first line *, then / (new line, same paragraph).", linebreak="NEWLINE"),
    t("ZDB_RAK_SO10_ITF", "EN", "Expert ITF lines",
      "/*|Comment line: not printed\n*|Dear <B>customer</>,\n/:|INCLUDE ZDB_RAK_SO10_GREET OBJECT TEXT ID ST LANGUAGE EN\n*|Text after the include.\n |Continued on the same paragraph.",
      "Format ITF: tags and content stored exactly (comment, character format, INCLUDE command, continuation).", fmt="ITF"),
    t("ZDB_RAK_SO10_PARTS", "EN", "Text split over rows", "Second part (row order does not matter: Part decides).", "Part 2 of 2.", part=2),
    t("ZDB_RAK_SO10_PARTS", "EN", "Text split over rows", "First part.", "Part 1 of 2: parts are joined in Part order with a line break.", part=1),
    t("ZDB_RAK_SO10_BLANKS", "EN", "Blanks and invisible characters",
      "\n   Indented first line\tafter a tab\nNon\u00a0breaking\u00a0spaces and trailing blanks   \n\n\nTwo empty lines above.\n\n",
      "Empty lines at start/end removed; tab and non-breaking spaces become blanks; trailing blanks dropped (warnings shown)."),
    # ---- intentional errors: these rows must show INVALID and are not sent
    t("ZDB_RAK_SO10_BADLANG", "E", "Wrong language key", "Hello", "INVALID on purpose: E is SAP's one-letter key; ISO EN is expected."),
    t("ZDB_RAK_SO10_EMPTY", "EN", "Empty text", "   \n  ", "INVALID on purpose: an empty text would delete the text in SAP."),
    t("ZDB_RAK_SO10_DUP", "EN", "Duplicate row", "First", "INVALID on purpose: same Name+Language twice without Part numbers."),
    t("ZDB_RAK_SO10_DUP", "EN", "Duplicate row", "Second", "INVALID on purpose (second row of the duplicate)."),
    t("ZDB RAK SO10 SPACE", "EN", "Blank in the name", "Hello", "INVALID on purpose: blanks are not allowed in names."),
    t("ZDB_RAK_SO10_EMOJI", "EN", "Emoji", "Thanks \U0001F600", "INVALID on purpose: SAPscript cannot store emoji."),
]
notes1 = [
    "DDIC Builder - SO10 test, run 1 of 2 (create). System ACA/900, client 900. Only standard texts named ZDB_RAK_SO10_*.",
    "",
    "1. In Eclipse: Window > DDIC Builder. System: ACA/900. Excel file: this workbook. Press 1. Check.",
    "   Expected: 11 texts READY (new), 5 INVALID (the rows marked 'on purpose'; the two DUP rows count as one).",
    "   Double-click any row to see the ITF lines that will be saved and how they read.",
    "2. Press 2. Create & Activate and confirm. Expected: 11 texts SAVED, each 'read back identical'.",
    "3. Look at a few texts in SO10 (e.g. ZDB_RAK_SO10_SPECIAL, ZDB_RAK_SO10_LONG in French, ZDB_RAK_SO10_ITF) and in the logs folder.",
    "4. Then run test 2 (overwrite). To test transports too: put an open ACA request of yours in Settings > TextTransport and re-run with new names.",
    "Cleanup afterwards: SO10 > Text name ZDB_RAK_SO10_* > Delete, per language (or keep them for later tests).",
]
settings1 = [
    ["System", "ACA/900", "The plug-in refuses to run this file on another system."],
    ["TextID", "ST", "Standard texts."],
    ["TextIfExists", "SKIP", "Run 1 only creates; existing texts are left alone."],
    ["TextTransport", "", "Optional: an open ACA transport of yours, to test the R3TR TEXT entries."],
]

run2 = [
    t("ZDB_RAK_SO10_GREET", "EN", "Greeting (EN) - version 2", "Dear customer,\n\nThank you for your order & your trust.\nKind regards,\nThe Lacoste team",
      "OVERWRITE: replaced; the version from run 1 is saved to a backup workbook first.", ifexists="OVERWRITE"),
    t("ZDB_RAK_SO10_GREET", "FR", "", "Chère cliente, cher client,\n\nMerci pour votre commande et votre confiance.\nL'équipe Lacoste",
      "OVERWRITE with an empty Title: the existing title is kept.", ifexists="OVERWRITE"),
    t("ZDB_RAK_SO10_GREET", "ES", "Saludo (ES)", "Estimado cliente:\n\nGracias por su pedido.\nAtentamente", "New language for an existing name: created."),
    t("ZDB_RAK_SO10_SPECIAL", "EN", "Special characters", "This must NOT be saved.", "SKIP: already exists from run 1, so it stays EXISTS and unchanged."),
]
notes2 = [
    "DDIC Builder - SO10 test, run 2 of 2 (overwrite). Run test 1 first.",
    "",
    "1. Check. Expected: GREET EN and FR READY with 'will be REPLACED' (who/when changed them is shown), GREET ES READY (new), SPECIAL EXISTS.",
    "2. Create & Activate: a second dialog lists the texts to replace. Confirm.",
    "   Expected: EN and FR UPDATED, ES SAVED, SPECIAL untouched. The log names the backup workbook (logs folder, ..._SO10_backup.xlsx).",
    "3. Open the backup workbook: it holds the run-1 versions in Format ITF, set to OVERWRITE. Running it restores them (try it).",
    "4. Optional: Export SO10..., name ZDB_RAK_SO10_*, to see every text exactly as SAP stores it.",
]
settings2 = [
    ["System", "ACA/900", ""],
    ["TextIfExists", "SKIP", "Rows say OVERWRITE where they should replace."],
]

out = sys.argv[1]
book(out + "/DDIC_Builder_Test_SO10_RAK_1_create.xlsx", settings1, run1, notes1)
book(out + "/DDIC_Builder_Test_SO10_RAK_2_overwrite.xlsx", settings2, run2, notes2)
