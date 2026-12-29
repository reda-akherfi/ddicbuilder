package com.ddicbuilder.adt.ui;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.ColumnViewerToolTipSupport;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.program.Program;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.part.ViewPart;

import com.ddicbuilder.adt.adt.AdtBridge;
import com.ddicbuilder.adt.adt.AdtSystem;
import com.ddicbuilder.adt.ddic.Builder;
import com.ddicbuilder.adt.ddic.SqlChecks;
import com.ddicbuilder.adt.ddic.Validator;
import com.ddicbuilder.adt.io.RunLog;
import com.ddicbuilder.adt.io.SpecReader;
import com.ddicbuilder.adt.model.PlanItem;
import com.ddicbuilder.adt.model.Workbook;
import com.ddicbuilder.adt.text.So10Runner;

/**
 * Pick a system and an Excel file, Check (file + SAP, nothing is changed), then Create &amp; Activate.
 * Double-click a row to see the XML that is (or would be) sent.
 */
public class DdicBuilderView extends ViewPart {
    public static final String ID = "com.ddicbuilder.adt.views.builder";
    private static final String TEMPLATE = "/templates/DDIC_Builder_Template.xlsx";

    private Combo systemCombo;
    private Text fileText;
    private Button checkButton;
    private Button createButton;
    private Label summary;
    private TableViewer viewer;
    private Text log;

    private List<AdtSystem> systems = new ArrayList<>();
    private final Properties state = new Properties();

    /** The last check: valid for this system and this file version only. */
    private Validator.Result checked;
    private Workbook checkedWorkbook;
    private AdtSystem checkedSystem;
    private File checkedFile;
    private long checkedStamp;
    private String checkedSummary = "";
    private boolean running;

    @Override
    public void createPartControl(Composite parent) {
        loadState();
        parent.setLayout(new GridLayout(1, false));

        Composite top = new Composite(parent, SWT.NONE);
        top.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        GridLayout tl = new GridLayout(4, false);
        tl.marginWidth = 0;
        tl.marginHeight = 0;
        top.setLayout(tl);

        new Label(top, SWT.NONE).setText("System:");
        systemCombo = new Combo(top, SWT.READ_ONLY | SWT.DROP_DOWN);
        systemCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        systemCombo.addListener(SWT.Selection, e -> {
            state.setProperty("system", systemCombo.getText());
            saveState();
            invalidate();
        });
        Button refresh = new Button(top, SWT.PUSH);
        refresh.setText("Refresh");
        refresh.setToolTipText("Read the open ABAP projects again");
        refresh.addListener(SWT.Selection, e -> loadSystems());
        new Label(top, SWT.NONE);

        new Label(top, SWT.NONE).setText("Excel file:");
        fileText = new Text(top, SWT.BORDER);
        fileText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        fileText.setText(state.getProperty("file", ""));
        fileText.addListener(SWT.Modify, e -> invalidate());
        Button browse = new Button(top, SWT.PUSH);
        browse.setText("Browse…");
        browse.addListener(SWT.Selection, e -> browse());
        Button template = new Button(top, SWT.PUSH);
        template.setText("Template…");
        template.setToolTipText("Save an empty workbook with all sheets, columns and examples, and open it");
        template.addListener(SWT.Selection, e -> saveTemplate());

        Composite actions = new Composite(parent, SWT.NONE);
        actions.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        GridLayout al = new GridLayout(7, false);
        al.marginWidth = 0;
        al.marginHeight = 0;
        actions.setLayout(al);
        checkButton = new Button(actions, SWT.PUSH);
        checkButton.setText("1. Check");
        checkButton.setToolTipText("Read the file, validate it and look in SAP what exists. Changes nothing.");
        checkButton.addListener(SWT.Selection, e -> check());
        createButton = new Button(actions, SWT.PUSH);
        createButton.setText("2. Create && Activate");
        createButton.setToolTipText("Create and activate the READY domains and data elements, save the READY SO10 texts, then verify. Enabled after a clean check.");
        createButton.setEnabled(false);
        createButton.addListener(SWT.Selection, e -> create());
        Button copy = new Button(actions, SWT.PUSH);
        copy.setText("Copy Table");
        copy.setToolTipText("Copy all rows as tab-separated text (paste into Excel or a chat)");
        copy.addListener(SWT.Selection, e -> copyTable());
        Button export = new Button(actions, SWT.PUSH);
        export.setText("Export SO10…");
        export.setToolTipText("Read existing standard texts into a workbook (to see how SAP stores them, edit, or copy them)");
        export.addListener(SWT.Selection, e -> exportTexts());
        Button logs = new Button(actions, SWT.PUSH);
        logs.setText("Logs Folder");
        logs.setToolTipText(RunLog.logsDir().getAbsolutePath());
        logs.addListener(SWT.Selection, e -> Program.launch(RunLog.logsDir().getAbsolutePath()));
        summary = new Label(actions, SWT.NONE);
        summary.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        SashForm sash = new SashForm(parent, SWT.VERTICAL);
        sash.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        createTable(sash);
        log = new Text(sash, SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL | SWT.BORDER);
        log.setFont(JFaceResources.getTextFont());
        sash.setWeights(new int[] { 70, 30 });

        loadSystems();
        log("Pick the system and the Excel file, then 1. Check. Template… gives a workbook to start from.");
    }

    private void createTable(Composite parent) {
        viewer = new TableViewer(parent, SWT.BORDER | SWT.FULL_SELECTION | SWT.MULTI);
        Table t = viewer.getTable();
        t.setHeaderVisible(true);
        t.setLinesVisible(true);
        viewer.setContentProvider(ArrayContentProvider.getInstance());
        ColumnViewerToolTipSupport.enableFor(viewer);
        column("Status", 80, it -> it.status.name(), true);
        column("Type", 90, PlanItem::typeLabel, false);
        column("Name", 200, PlanItem::displayName, false);
        column("Description", 220, PlanItem::description, false);
        column("Technical type", 130, PlanItem::typeSummary, false);
        column("Package", 90, it -> it.packageName, false);
        column("Transport", 95, it -> it.transport, false);
        column("Row", 45, it -> Integer.toString(it.row()), false);
        column("Message", 600, PlanItem::detail, false);
        viewer.addDoubleClickListener(e -> {
            Object o = ((IStructuredSelection) e.getSelection()).getFirstElement();
            if (o instanceof PlanItem) new XmlDialog(getSite().getShell(), (PlanItem) o).open();
        });
    }

    private interface Cell {
        String text(PlanItem it);
    }

    private void column(String title, int width, Cell cell, boolean colored) {
        TableViewerColumn c = new TableViewerColumn(viewer, SWT.LEFT);
        c.getColumn().setText(title);
        c.getColumn().setWidth(width);
        c.getColumn().setResizable(true);
        c.setLabelProvider(new ColumnLabelProvider() {
            @Override
            public String getText(Object element) {
                return cell.text((PlanItem) element);
            }

            @Override
            public String getToolTipText(Object element) {
                return ((PlanItem) element).detail();
            }

            @Override
            public Color getForeground(Object element) {
                return colored ? statusColor(((PlanItem) element).status) : null;
            }
        });
    }

    private Color statusColor(PlanItem.Status s) {
        Display d = viewer.getTable().getDisplay();
        switch (s) {
            case ACTIVE:
            case SAVED:
            case UPDATED:
                return d.getSystemColor(SWT.COLOR_DARK_GREEN);
            case CREATED:
                return d.getSystemColor(SWT.COLOR_DARK_BLUE);
            case INVALID:
            case FAILED:
                return d.getSystemColor(SWT.COLOR_RED);
            case BLOCKED:
            case INACTIVE:
                return d.getSystemColor(SWT.COLOR_DARK_YELLOW);
            case EXISTS:
                return d.getSystemColor(SWT.COLOR_DARK_GRAY);
            default:
                return null;
        }
    }

    // ------------------------------------------------------------------ systems and files

    private void loadSystems() {
        systems = AdtBridge.discoverSystems();
        systemCombo.removeAll();
        for (AdtSystem s : systems) systemCombo.add(s.toString());
        String wanted = state.getProperty("system", "");
        int sel = systems.isEmpty() ? -1 : 0;
        for (int i = 0; i < systems.size(); i++) {
            if (systems.get(i).toString().equals(wanted)) sel = i;
        }
        if (sel >= 0) systemCombo.select(sel);
        if (systems.isEmpty()) {
            String why = AdtBridge.lastDiscoveryError();
            log("No open ABAP project found. Open one in Project Explorer, then Refresh." + (why.isEmpty() ? "" : " (" + why + ")"));
        }
        invalidate();
    }

    private AdtSystem selectedSystem() {
        int i = systemCombo.getSelectionIndex();
        return i >= 0 && i < systems.size() ? systems.get(i) : null;
    }

    private void browse() {
        FileDialog fd = new FileDialog(getSite().getShell(), SWT.OPEN);
        fd.setText("Excel file with domains and data elements");
        fd.setFilterExtensions(new String[] { "*.xlsx", "*.*" });
        fd.setFilterNames(new String[] { "Excel workbook (*.xlsx)", "All files" });
        File cur = new File(fileText.getText().trim());
        if (cur.getParentFile() != null && cur.getParentFile().isDirectory()) fd.setFilterPath(cur.getParent());
        String p = fd.open();
        if (p != null) {
            fileText.setText(p);
            state.setProperty("file", p);
            saveState();
        }
    }

    private void saveTemplate() {
        FileDialog fd = new FileDialog(getSite().getShell(), SWT.SAVE);
        fd.setText("Save the DDIC Builder template");
        fd.setFilterExtensions(new String[] { "*.xlsx" });
        fd.setFileName("DDIC_Builder_Template.xlsx");
        fd.setOverwrite(true);
        String p = fd.open();
        if (p == null) return;
        try (InputStream in = DdicBuilderView.class.getResourceAsStream(TEMPLATE)) {
            if (in == null) throw new IllegalStateException("template missing from the plug-in");
            Files.copy(in, new File(p).toPath(), StandardCopyOption.REPLACE_EXISTING);
            fileText.setText(p);
            state.setProperty("file", p);
            saveState();
            log("Template saved to " + p);
            Program.launch(p);
        } catch (Exception ex) {
            MessageDialog.openError(getSite().getShell(), "DDIC Builder", "Cannot save the template: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ check

    private void check() {
        if (running) return;
        Shell shell = getSite().getShell();
        AdtSystem sys = selectedSystem();
        File file = new File(fileText.getText().trim());
        if (sys == null) {
            MessageDialog.openInformation(shell, "DDIC Builder", "Open an ABAP project in Project Explorer first, then Refresh.");
            return;
        }
        if (!file.isFile()) {
            MessageDialog.openInformation(shell, "DDIC Builder", "Choose the Excel file first (Browse…), or start from the Template….");
            return;
        }
        state.setProperty("file", file.getAbsolutePath());
        saveState();
        invalidate();
        log("---- Check " + file.getName() + " on " + sys.label());

        Workbook wb;
        try {
            wb = SpecReader.read(file);
        } catch (Exception ex) {
            log("Cannot read the file: " + ex.getMessage());
            MessageDialog.openError(shell, "DDIC Builder", ex.getMessage() + "\n\nIf the file is open in Excel, save it first.");
            return;
        }
        long stamp = file.lastModified();
        Workbook book = wb;
        Validator.Result res = Validator.check(wb);
        if (!wb.system.isEmpty() && !sys.matches(wb.system)) {
            res.fileProblems.add(0, "This file is meant for " + wb.system + " (Settings > System), but " + sys.label()
                    + " is selected. Pick that system, or change the Settings sheet.");
        }
        viewer.setInput(res.items);
        for (String p : res.fileProblems) log("FILE: " + p);
        int invalid = res.count(PlanItem.Status.INVALID);
        log("File: " + wb.domains.size() + " domain(s), " + wb.dataElements.size() + " data element(s); "
                + invalid + " with errors. Now asking " + sys.label() + " what exists...");

        try {
            if (!AdtBridge.ensureLoggedOn(sys, PlatformUI.getWorkbench().getProgressService())) {
                log("Logon cancelled.");
                return;
            }
        } catch (Throwable t) {
            // the SQL below reports the real problem
        }

        setRunning(true);
        Display display = shell.getDisplay();
        Job job = new Job("DDIC Builder: check on " + sys.label()) {
            @Override
            protected IStatus run(IProgressMonitor monitor) {
                String error = null;
                try {
                    builder(sys, display, null, monitor).check(res);
                } catch (Throwable t) {
                    error = AdtBridge.describe(t);
                }
                String err = error;
                display.asyncExec(() -> {
                    if (viewer.getTable().isDisposed()) return;
                    setRunning(false);
                    viewer.refresh();
                    if (err != null) {
                        log("SAP check failed: " + err);
                        summary.setText("Check failed: see the log below.");
                        return;
                    }
                    checked = res;
                    checkedWorkbook = book;
                    checkedSystem = sys;
                    checkedFile = file;
                    checkedStamp = stamp;
                    checkedSummary = counts(res);
                    log("Check done: " + checkedSummary);
                    if (!res.fileProblems.isEmpty()) log("Fix the file problems above and Check again before creating.");
                    updateButtons();
                });
                return Status.OK_STATUS;
            }
        };
        job.setUser(true);
        job.schedule();
    }

    // ------------------------------------------------------------------ create

    private void create() {
        if (running || checked == null) return;
        Shell shell = getSite().getShell();
        AdtSystem sys = selectedSystem();
        if (sys != checkedSystem || checkedFile.lastModified() != checkedStamp) {
            MessageDialog.openInformation(shell, "DDIC Builder", "The file or the system changed since the check. Check again first.");
            invalidate();
            return;
        }
        int doms = 0;
        int dtels = 0;
        int newTexts = 0;
        int replaceTexts = 0;
        List<String> targets = new ArrayList<>();
        List<String> textTargets = new ArrayList<>();
        List<String> replaced = new ArrayList<>();
        for (PlanItem it : checked.items) {
            if (it.status != PlanItem.Status.READY) continue;
            if (it.kind == PlanItem.Kind.TEXT) {
                if (it.replaces) {
                    replaceTexts++;
                    if (replaced.size() < 12) replaced.add(it.displayName());
                } else {
                    newTexts++;
                }
                String t = it.transport.isEmpty() ? "no transport" : it.transport;
                if (!textTargets.contains(t)) textTargets.add(t);
                continue;
            }
            if (it.kind == PlanItem.Kind.DOMAIN) doms++;
            else dtels++;
            String t = it.packageName + (it.transport.isEmpty() ? "" : " / " + it.transport);
            if (!targets.contains(t)) targets.add(t);
        }
        StringBuilder msg = new StringBuilder("Run on " + sys.label() + " (" + sys.projectName + "):\n\n");
        if (doms + dtels > 0) {
            msg.append("  ").append(doms).append(" domain(s) and ").append(dtels).append(" data element(s): create and activate\n")
                    .append("     package / transport: ").append(String.join(", ", targets)).append("\n\n");
        }
        if (newTexts + replaceTexts > 0) {
            msg.append("  ").append(newTexts).append(" new SO10 text(s)");
            if (replaceTexts > 0) msg.append(" and ").append(replaceTexts).append(" SO10 text(s) to REPLACE");
            msg.append("\n     client ").append(sys.client.isEmpty() ? "?" : sys.client)
                    .append(" (standard texts belong to one client); transport: ").append(String.join(", ", textTargets))
                    .append("\n     saved through a temporary helper class in $TMP, which is deleted afterwards\n\n");
        }
        msg.append("Rows marked EXISTS, INVALID or BLOCKED are not touched. Go ahead?");
        if (!MessageDialog.openConfirm(shell, "DDIC Builder", msg.toString())) return;
        if (replaceTexts > 0) {
            String q = "These " + replaceTexts + " existing SO10 text(s) will be REPLACED on " + sys.label() + ":\n\n  "
                    + String.join("\n  ", replaced) + (replaceTexts > replaced.size() ? "\n  ..." : "")
                    + "\n\nTheir current version is read and saved to a backup workbook in the logs folder first; a text "
                    + "whose backup fails is not replaced. Replace them?";
            if (!MessageDialog.openQuestion(shell, "DDIC Builder: replace SO10 texts", q)) return;
        }
        boolean hasTexts = newTexts + replaceTexts > 0;
        int lineWidth = checkedWorkbook == null ? 72 : checkedWorkbook.textLineWidth;

        RunLog runLog;
        try {
            runLog = new RunLog(sys.label());
        } catch (Exception ex) {
            runLog = null;
            log("Could not open a log file: " + ex.getMessage());
        }
        RunLog rl = runLog;
        if (rl != null) {
            rl.write("start", null, "system=" + sys.label() + " project=" + sys.projectName + " file=" + checkedFile.getAbsolutePath());
            for (PlanItem it : checked.items) rl.write("plan", it, it.detail());
        }
        log("---- Create on " + sys.label() + (rl != null ? "  (log: " + rl.file().getAbsolutePath() + ")" : ""));
        Validator.Result res = checked;
        setRunning(true);
        Display display = shell.getDisplay();
        Job job = new Job("DDIC Builder: create on " + sys.label()) {
            private String backup;
            private String leftover;

            @Override
            protected IStatus run(IProgressMonitor monitor) {
                String error = null;
                try {
                    Builder.Listener listener = listener(display, rl);
                    SqlChecks.Runner sql = sqlRunner(sys, monitor);
                    Builder b = new Builder(sql, listener);
                    So10Runner texts = hasTexts
                            ? new So10Runner(new AdtTextOps(sys, monitor), sql, listener, RunLog.logsDir(), sys.label(), lineWidth)
                            : null;
                    b.run(res.items, poster(sys, monitor), monitor::isCanceled, texts);
                    if (texts != null && texts.backupFile != null) backup = texts.backupFile.getAbsolutePath();
                    if (texts != null && !texts.classDeleted) {
                        leftover = texts.className;
                    }
                } catch (Throwable t) {
                    error = AdtBridge.describe(t);
                }
                String err = error;
                if (rl != null) {
                    for (PlanItem it : res.items) rl.write("final", it, it.detail());
                    rl.write("end", null, err == null ? counts(res) : "error: " + err);
                    rl.close();
                }
                display.asyncExec(() -> {
                    if (viewer.getTable().isDisposed()) return;
                    setRunning(false);
                    viewer.refresh();
                    if (err != null) log("Run stopped: " + err);
                    log("Done: " + counts(res));
                    if (backup != null) log("Backup of the replaced SO10 texts: " + backup);
                    if (leftover != null) {
                        MessageDialog.openWarning(getSite().getShell(), "DDIC Builder", "The temporary helper class " + leftover
                                + " could not be deleted. Delete it in Project Explorer: Local Objects ($TMP) > Source Code Library > Classes.");
                    }
                    checked = null; // a second run needs a fresh check
                    updateButtons();
                    summary.setText("Done: " + counts(res) + "   (Check again before another run)");
                });
                return Status.OK_STATUS;
            }
        };
        job.setUser(true);
        job.schedule();
    }

    private Builder builder(AdtSystem sys, Display display, RunLog rl, IProgressMonitor monitor) {
        return new Builder(sqlRunner(sys, monitor), listener(display, rl));
    }

    private static SqlChecks.Runner sqlRunner(AdtSystem sys, IProgressMonitor monitor) {
        return (statement, rows) -> AdtBridge.runSql(sys, statement, rows, monitor);
    }

    private Builder.Listener listener(Display display, RunLog rl) {
        return new Builder.Listener() {
            @Override
            public void changed(PlanItem item) {
                display.asyncExec(() -> {
                    if (!viewer.getTable().isDisposed()) viewer.update(item, null);
                });
            }

            @Override
            public void log(String line) {
                display.asyncExec(() -> DdicBuilderView.this.log(line));
            }

            @Override
            public void event(String kind, PlanItem item, String detail) {
                if (rl != null) rl.write(kind, item, detail);
            }
        };
    }

    private static Builder.Poster poster(AdtSystem sys, IProgressMonitor monitor) {
        return new Builder.Poster() {
            @Override
            public byte[] post(String uri, String contentType, String accept, byte[] body) throws Exception {
                return AdtBridge.post(sys, uri, contentType, accept, body, monitor);
            }

            @Override
            public boolean mediaTypeRefused(Exception e) {
                return AdtBridge.mediaTypeRefused(e);
            }

            @Override
            public String describe(Throwable t) {
                return AdtBridge.describe(t);
            }
        };
    }

    // ------------------------------------------------------------------ export

    private void exportTexts() {
        if (running) return;
        Shell shell = getSite().getShell();
        AdtSystem sys = selectedSystem();
        if (sys == null) {
            MessageDialog.openInformation(shell, "DDIC Builder", "Open an ABAP project in Project Explorer first, then Refresh.");
            return;
        }
        ExportDialog d = new ExportDialog(shell, sys.label(), state.getProperty("exportPattern", "Z*"));
        if (d.open() != ExportDialog.OK) return;
        state.setProperty("exportPattern", d.patternValue);
        saveState();
        FileDialog fd = new FileDialog(shell, SWT.SAVE);
        fd.setText("Save the exported SO10 texts");
        fd.setFilterExtensions(new String[] { "*.xlsx" });
        fd.setFileName("SO10_" + sys.label().replaceAll("[^A-Za-z0-9]+", "-") + "_"
                + d.patternValue.replaceAll("[^A-Za-z0-9_]+", "") + ".xlsx");
        fd.setOverwrite(true);
        String path = fd.open();
        if (path == null) return;
        File target = new File(path);
        try {
            if (!AdtBridge.ensureLoggedOn(sys, PlatformUI.getWorkbench().getProgressService())) return;
        } catch (Throwable t) {
            // reported by the run
        }
        log("---- Export SO10 texts " + d.patternValue + " (ID " + d.idValue
                + (d.languageValue.isEmpty() ? "" : ", " + d.languageValue) + ") from " + sys.label());
        setRunning(true);
        Display display = shell.getDisplay();
        String pattern = d.patternValue;
        String id = d.idValue;
        String lang = d.languageValue;
        Job job = new Job("DDIC Builder: export SO10 texts from " + sys.label()) {
            @Override
            protected IStatus run(IProgressMonitor monitor) {
                StringBuilder notes = new StringBuilder();
                String result;
                try {
                    int n = com.ddicbuilder.adt.text.So10Export.export(new AdtTextOps(sys, monitor), sys.label(), pattern, id,
                            lang, target, notes);
                    result = n + " text(s) exported to " + target.getAbsolutePath();
                } catch (Throwable t) {
                    result = "Export failed: " + AdtBridge.describe(t);
                }
                String r = result;
                display.asyncExec(() -> {
                    if (viewer.getTable().isDisposed()) return;
                    setRunning(false);
                    for (String line : notes.toString().split("\n")) if (!line.isBlank()) log(line);
                    log(r);
                    if (r.contains("exported to")) Program.launch(target.getAbsolutePath());
                });
                return Status.OK_STATUS;
            }
        };
        job.setUser(true);
        job.schedule();
    }

    // ------------------------------------------------------------------ helpers

    private static String counts(Validator.Result res) {
        StringBuilder sb = new StringBuilder();
        for (PlanItem.Status s : PlanItem.Status.values()) {
            int n = res.count(s);
            if (n > 0) sb.append(sb.length() > 0 ? ", " : "").append(n).append(' ').append(s.name());
        }
        if (!res.fileProblems.isEmpty()) sb.append(sb.length() > 0 ? ", " : "").append(res.fileProblems.size()).append(" FILE PROBLEM(S)");
        return sb.length() == 0 ? "nothing to do" : sb.toString();
    }

    private void invalidate() {
        checked = null;
        if (createButton != null && !createButton.isDisposed()) updateButtons();
    }

    private void setRunning(boolean r) {
        running = r;
        updateButtons();
    }

    private void updateButtons() {
        if (checkButton.isDisposed()) return;
        checkButton.setEnabled(!running);
        boolean ok = !running && checked != null && checked.fileProblems.isEmpty() && checked.count(PlanItem.Status.READY) > 0;
        createButton.setEnabled(ok);
        if (running) summary.setText("Working…");
        else if (checked != null) {
            summary.setText(checkedSummary + (ok ? "   →  ready to create"
                    : checked.fileProblems.isEmpty() ? "   (nothing to create)" : "   (fix the file problems first)"));
        }
        summary.getParent().layout();
    }

    private void copyTable() {
        Object in = viewer.getInput();
        if (!(in instanceof List)) return;
        StringBuilder sb = new StringBuilder("Status\tType\tName\tDescription\tTechnical type\tPackage\tTransport\tRow\tMessage\n");
        for (Object o : (List<?>) in) {
            PlanItem it = (PlanItem) o;
            sb.append(it.status).append('\t').append(it.typeLabel()).append('\t').append(it.displayName()).append('\t')
                    .append(it.description()).append('\t').append(it.typeSummary()).append('\t').append(it.packageName)
                    .append('\t').append(it.transport).append('\t').append(it.row()).append('\t')
                    .append(it.detail().replace('\t', ' ').replace('\n', ' ')).append('\n');
        }
        Clipboard cb = new Clipboard(viewer.getTable().getDisplay());
        try {
            cb.setContents(new Object[] { sb.toString() }, new Transfer[] { TextTransfer.getInstance() });
        } finally {
            cb.dispose();
        }
        log("Table copied to the clipboard.");
    }

    private void log(String line) {
        if (log == null || log.isDisposed()) return;
        log.append(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "  " + line + System.lineSeparator());
    }

    private void loadState() {
        File f = new File(RunLog.home(), "state.properties");
        if (!f.isFile()) return;
        try (InputStream in = new FileInputStream(f)) {
            state.load(in);
        } catch (Exception ignored) {
            // start fresh
        }
    }

    private void saveState() {
        try (OutputStream out = new FileOutputStream(new File(RunLog.home(), "state.properties"))) {
            state.store(out, "DDIC Builder");
        } catch (Exception ignored) {
            // not important
        }
    }

    @Override
    public void setFocus() {
        fileText.setFocus();
    }
}
