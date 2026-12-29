package com.ddicbuilder.adt.ui;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

import com.ddicbuilder.adt.model.PlanItem;

/** Shows one object's status, messages and the XML that is (or would be) sent to SAP. */
class XmlDialog extends Dialog {
    private final PlanItem item;

    XmlDialog(Shell parent, PlanItem item) {
        super(parent);
        this.item = item;
        setShellStyle(getShellStyle() | SWT.RESIZE | SWT.MAX);
    }

    @Override
    protected void configureShell(Shell s) {
        super.configureShell(s);
        s.setText(item.typeLabel() + " " + item.displayName() + " (" + item.status + ")");
    }

    @Override
    protected Control createDialogArea(Composite parent) {
        Composite area = (Composite) super.createDialogArea(parent);
        StringBuilder sb = new StringBuilder();
        sb.append("Status:    ").append(item.status).append('\n');
        if (item.kind == PlanItem.Kind.TEXT) {
            sb.append("Row(s):    ").append(item.text.rows).append('\n');
            sb.append("Text:      object TEXT, ID ").append(item.text.textId).append(", name ").append(item.text.name)
                    .append(", language ").append(item.text.language).append('\n');
            sb.append("Title:     ").append(item.text.title.isEmpty() ? "-" : item.text.title).append('\n');
            sb.append("Style:     ").append(item.text.style.isEmpty() ? "-" : item.text.style).append('\n');
            sb.append("Existing:  ").append(item.replaces ? "yes, will be replaced (backup first)" : item.text.overwrite ? "no (or not checked yet)" : "skip if it exists").append('\n');
            sb.append("Transport: ").append(item.transport.isEmpty() ? "- (not recorded)" : item.transport
                    + "  (entry R3TR TEXT TEXT," + item.text.name + "," + item.text.textId + ",<SAP language key>)").append('\n');
        } else {
            sb.append("Row:       ").append(item.row()).append('\n');
            sb.append("Package:   ").append(item.packageName).append('\n');
            sb.append("Transport: ").append(item.transport.isEmpty() ? "-" : item.transport).append('\n');
            sb.append("ADT URI:   ").append(item.objectUri).append('\n');
        }
        if (!item.message.isEmpty()) sb.append("\n").append(item.message).append('\n');
        for (String e : item.errors) sb.append("ERROR:   ").append(e).append('\n');
        for (String w : item.warnings) sb.append("WARNING: ").append(w).append('\n');
        if (item.kind == PlanItem.Kind.TEXT) {
            sb.append("\n---- ITF: what is saved with SAVE_TEXT ----\n").append(item.xml);
        } else {
            sb.append("\n---- XML ").append(item.xml.isEmpty() ? "(none: the object has errors)" : "sent with POST").append(" ----\n");
            sb.append(item.xml.replace("><", ">\n<"));
        }
        Text t = new Text(area, SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL | SWT.BORDER);
        t.setFont(JFaceResources.getTextFont());
        t.setText(sb.toString());
        t.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        return area;
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent) {
        createButton(parent, IDialogConstants.OK_ID, "Close", true);
    }

    @Override
    protected Point getInitialSize() {
        return new Point(900, 640);
    }
}
