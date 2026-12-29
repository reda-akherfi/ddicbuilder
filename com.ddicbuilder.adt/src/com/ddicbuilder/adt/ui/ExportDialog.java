package com.ddicbuilder.adt.ui;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

/** Which SO10 texts to export: name pattern, text ID, language. */
class ExportDialog extends Dialog {
    private Text pattern;
    private Text id;
    private Text language;
    String patternValue;
    String idValue;
    String languageValue;
    private final String systemLabel;
    private final String lastPattern;

    ExportDialog(Shell parent, String systemLabel, String lastPattern) {
        super(parent);
        this.systemLabel = systemLabel;
        this.lastPattern = lastPattern == null || lastPattern.isEmpty() ? "Z*" : lastPattern;
    }

    @Override
    protected void configureShell(Shell s) {
        super.configureShell(s);
        s.setText("Export SO10 texts from " + systemLabel);
    }

    @Override
    protected Control createDialogArea(Composite parent) {
        Composite area = (Composite) super.createDialogArea(parent);
        Composite c = new Composite(area, SWT.NONE);
        c.setLayout(new GridLayout(2, false));
        c.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        Label info = new Label(c, SWT.WRAP);
        info.setText("Reads standard texts into a workbook in the DDIC Builder format (Format ITF: the lines exactly as "
                + "SAP stores them), at most 500. Nothing is changed in SAP; a temporary helper class in $TMP does the "
                + "reading and is deleted again.");
        GridData gd = new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1);
        gd.widthHint = 460;
        info.setLayoutData(gd);
        pattern = field(c, "Name (* = any):", lastPattern);
        id = field(c, "Text ID:", "ST");
        language = field(c, "Language (ISO, empty = all):", "");
        return area;
    }

    private static Text field(Composite c, String label, String value) {
        new Label(c, SWT.NONE).setText(label);
        Text t = new Text(c, SWT.BORDER);
        t.setText(value);
        t.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        return t;
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent) {
        createButton(parent, IDialogConstants.OK_ID, "Export…", true);
        createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, false);
    }

    @Override
    protected void okPressed() {
        patternValue = pattern.getText().trim().toUpperCase();
        idValue = id.getText().trim().toUpperCase();
        languageValue = language.getText().trim().toUpperCase();
        if (patternValue.isEmpty() || patternValue.equals("*") || patternValue.equals("%")) {
            pattern.setFocus();
            pattern.setText("Z*");
            return;
        }
        if (idValue.isEmpty()) idValue = "ST";
        if (!languageValue.isEmpty() && !languageValue.matches("[A-Z]{2}")) {
            language.setFocus();
            language.selectAll();
            return;
        }
        super.okPressed();
    }
}
