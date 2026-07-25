// Copyright (C) 2026 The Android Open Source Project
//
// cmd spoof 子命令实现。由 SpoofManagerService.onShellCommand 委托调用。
// 用法：adb shell cmd spoof <subcommand> [args]
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/SpoofShellCommand.java

package com.android.server.spoof;

import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.ShellCommand;
import android.os.ShellCommand.ParentShell;
import android.spoof.SpoofConfig;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/** @hide */
final class SpoofShellCommand extends ShellCommand {

    private final SpoofManagerService mService;

    SpoofShellCommand(SpoofManagerService service) {
        super();
        mService = service;
    }

    @Override
    public int onCommand(String target) {
        if (target == null) {
            return handleDefaultCommands(null);
        }
        final PrintWriter pw = getOutPrintWriter();
        try {
            switch (target) {
                case "get":
                    return cmdGet(pw);
                case "set":
                    return cmdSet(pw);
                case "random":
                    return cmdRandom(pw);
                case "apply":
                    return cmdApply(pw);
                case "reset":
                    return cmdReset(pw);
                case "list-profiles":
                    return cmdListProfiles(pw);
                case "backup":
                    return cmdBackup(pw);
                case "restore":
                    return cmdRestore(pw);
                case "save-slot":
                    return cmdSaveSlot(pw);
                case "switch-slot":
                    return cmdSwitchSlot(pw);
                case "list-slots":
                    return cmdListSlots(pw);
                case "delete-slot":
                    return cmdDeleteSlot(pw);
                case "status":
                    return cmdStatus(pw);
                default:
                    return handleDefaultCommands(target);
            }
        } catch (Exception e) {
            pw.println("Error: " + e.getMessage());
            return 1;
        }
    }

    @Override
    public void onHelp() {
        final PrintWriter pw = getOutPrintWriter();
        pw.println("Spoof manager commands:");
        pw.println("  help");
        pw.println("    Print this help text.");
        pw.println("  get [key]");
        pw.println("    Show current spoofed value of key, or all overrides if key omitted.");
        pw.println("  set <key> <value>");
        pw.println("    Set a single override (not persisted until apply).");
        pw.println("  random [profile]");
        pw.println("    Generate a self-consistent random identity (optionally by profile name).");
        pw.println("  apply [--persist]");
        pw.println("    Apply current overrides; --persist also writes to disk.");
        pw.println("  reset");
        pw.println("    Clear all overrides and restore real device values.");
        pw.println("  list-profiles");
        pw.println("    List available device profiles.");
        pw.println("  backup -o <path> [-p pkg1,pkg2,...]");
        pw.println("    Backup spoof config + selected app data to a .spoofpkg file.");
        pw.println("  restore <path>");
        pw.println("    Restore config and app data from a .spoofpkg file.");
        pw.println("  save-slot <name> [-p pkg1,pkg2,...]");
        pw.println("    Save current identity (config + app data) as a named slot.");
        pw.println("  switch-slot <name>");
        pw.println("    Switch to a saved identity slot (no reboot, no re-login).");
        pw.println("  list-slots");
        pw.println("    List all saved identity slots.");
        pw.println("  delete-slot <name>");
        pw.println("    Delete a saved identity slot.");
        pw.println("  status");
        pw.println("    Show spoof service status (profile, override count, applied time).");
    }

    private int cmdGet(PrintWriter pw) {
        String key = getNextArg();
        SpoofConfig cfg = mService.getConfig();
        if (key != null) {
            String v = cfg.overrides.get(key);
            pw.println(key + "=" + (v != null ? v : "(not set)"));
            pw.println("real=" + mService.getRealValue(key));
        } else {
            if (cfg.overrides.isEmpty()) {
                pw.println("(no overrides active)");
            } else {
                pw.println("Active overrides (" + cfg.overrides.size() + "):");
                for (String k : new java.util.TreeSet<>(cfg.overrides.keySet())) {
                    pw.println("  " + k + " = " + cfg.overrides.get(k));
                }
            }
        }
        return 0;
    }

    private int cmdSet(PrintWriter pw) {
        String key = getNextArgRequired();
        String value = getNextArgRequired();
        mService.setOverride(key, value);
        pw.println("Set " + key + "=" + value + " (run 'apply' to take effect)");
        return 0;
    }

    private int cmdRandom(PrintWriter pw) {
        String profile = getNextArg();
        String chosen = mService.randomGenerate(profile);
        if (chosen == null) {
            pw.println("Failed to generate random identity");
            return 1;
        }
        pw.println("Generated identity from profile: " + chosen);
        pw.println("Run 'apply --persist' then reboot to take full effect.");
        return 0;
    }

    private int cmdApply(PrintWriter pw) {
        boolean persist = false;
        String opt;
        while ((opt = getNextOption()) != null) {
            if ("--persist".equals(opt)) persist = true;
        }
        mService.apply(persist);
        pw.println("Applied" + (persist ? " (persisted)" : "") + ". Reboot for full ro.* effect.");
        return 0;
    }

    private int cmdReset(PrintWriter pw) {
        mService.reset();
        pw.println("All overrides cleared, real values restored.");
        return 0;
    }

    private int cmdListProfiles(PrintWriter pw) {
        List<String> profiles = mService.listProfiles();
        if (profiles.isEmpty()) {
            pw.println("(no profiles available)");
        } else {
            pw.println("Available profiles (" + profiles.size() + "):");
            for (String p : profiles) {
                pw.println("  " + p);
            }
        }
        return 0;
    }

    private int cmdBackup(PrintWriter pw) {
        String outPath = null;
        List<String> pkgs = new ArrayList<>();
        String opt;
        while ((opt = getNextOption()) != null) {
            if ("-o".equals(opt)) {
                outPath = getNextArgRequired();
            } else if ("-p".equals(opt)) {
                String plist = getNextArgRequired();
                for (String p : plist.split(",")) {
                    String t = p.trim();
                    if (!t.isEmpty()) pkgs.add(t);
                }
            }
        }
        if (outPath == null) {
            pw.println("Error: -o <path> required");
            return 1;
        }
        long size = mService.backup(outPath, pkgs);
        if (size < 0) {
            pw.println("Backup failed");
            return 1;
        }
        pw.println("Backup ok: " + outPath + " (" + size + " bytes, " + pkgs.size() + " packages)");
        return 0;
    }

    private int cmdRestore(PrintWriter pw) {
        String path = getNextArgRequired();
        boolean ok = mService.restore(path);
        pw.println(ok ? "Restore ok" : "Restore failed");
        return ok ? 0 : 1;
    }

    private int cmdSaveSlot(PrintWriter pw) {
        String slotName = getNextArgRequired();
        List<String> pkgs = new ArrayList<>();
        String opt;
        while ((opt = getNextOption()) != null) {
            if ("-p".equals(opt)) {
                String plist = getNextArgRequired();
                for (String p : plist.split(",")) {
                    String t = p.trim();
                    if (!t.isEmpty()) pkgs.add(t);
                }
            }
        }
        boolean ok = mService.saveSlot(slotName, pkgs);
        pw.println(ok ? "Slot saved: " + slotName + " (" + pkgs.size() + " packages)"
                : "Save slot failed: " + slotName);
        return ok ? 0 : 1;
    }

    private int cmdSwitchSlot(PrintWriter pw) {
        String slotName = getNextArgRequired();
        boolean ok = mService.switchSlot(slotName);
        pw.println(ok ? "Switched to slot: " + slotName
                : "Switch slot failed: " + slotName);
        return ok ? 0 : 1;
    }

    private int cmdListSlots(PrintWriter pw) {
        List<String> slots = mService.listSlots();
        if (slots.isEmpty()) {
            pw.println("(no slots saved)");
        } else {
            pw.println("Saved slots (" + slots.size() + "):");
            for (String s : slots) pw.println("  " + s);
        }
        return 0;
    }

    private int cmdDeleteSlot(PrintWriter pw) {
        String slotName = getNextArgRequired();
        boolean ok = mService.deleteSlot(slotName);
        pw.println(ok ? "Slot deleted: " + slotName : "Delete slot failed: " + slotName);
        return ok ? 0 : 1;
    }

    private int cmdStatus(PrintWriter pw) {
        SpoofConfig cfg = mService.getConfig();
        pw.println("Spoof service status:");
        pw.println("  profile: " + (cfg.profileName != null ? cfg.profileName : "(manual)"));
        pw.println("  overrides: " + cfg.overrides.size());
        pw.println("  created: " + (cfg.createdAt > 0
                ? new java.util.Date(cfg.createdAt) : "n/a"));
        pw.println("  applied: " + (cfg.appliedAt > 0
                ? new java.util.Date(cfg.appliedAt) : "n/a"));
        return 0;
    }
}
