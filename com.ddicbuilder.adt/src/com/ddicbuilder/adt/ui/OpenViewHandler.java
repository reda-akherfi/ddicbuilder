package com.ddicbuilder.adt.ui;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.handlers.HandlerUtil;

/** Window > DDIC Builder. */
public class OpenViewHandler extends AbstractHandler {
    @Override
    public Object execute(ExecutionEvent event) throws ExecutionException {
        IWorkbenchWindow w = HandlerUtil.getActiveWorkbenchWindowChecked(event);
        try {
            w.getActivePage().showView(DdicBuilderView.ID);
        } catch (PartInitException e) {
            throw new ExecutionException("Cannot open the DDIC Builder view", e);
        }
        return null;
    }
}
