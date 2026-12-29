package com.ddicbuilder.adt.ui;

import java.util.List;

import org.eclipse.core.runtime.IProgressMonitor;

import com.ddicbuilder.adt.adt.AdtBridge;
import com.ddicbuilder.adt.adt.AdtClasses;
import com.ddicbuilder.adt.adt.AdtSystem;
import com.ddicbuilder.adt.text.So10Runner;

/** The SO10 runner's ADT calls, on one ABAP project. */
final class AdtTextOps implements So10Runner.Ops {
    private final AdtSystem sys;
    private final IProgressMonitor monitor;

    AdtTextOps(AdtSystem sys, IProgressMonitor monitor) {
        this.sys = sys;
        this.monitor = monitor;
    }

    @Override
    public void createClass(String name, String description) throws Exception {
        AdtClasses.create(sys, name, description, monitor);
    }

    @Override
    public void writeSource(String name, String source) throws Exception {
        AdtClasses.writeSource(sys, name, source, monitor);
    }

    @Override
    public List<String> activate(String name) throws Exception {
        return AdtClasses.activate(sys, name, monitor);
    }

    @Override
    public String run(String name) throws Exception {
        return AdtClasses.run(sys, name, monitor);
    }

    @Override
    public void deleteClass(String name) throws Exception {
        AdtClasses.delete(sys, name, monitor);
    }

    @Override
    public String describe(Throwable t) {
        return AdtBridge.describe(t);
    }
}
