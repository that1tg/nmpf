package io.github.that1tg.nmpf.core;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Client-side preferences for the integrated-server status report. */
public final class NmpfClientOptions {
    public static volatile boolean showHostReport = true;
    public static volatile boolean showLanIp = true;
    public static volatile boolean hideWanIp = false;
    public static volatile boolean checkServerStatus = true;
    private static Path file;

    private NmpfClientOptions() {}

    public static synchronized void set(boolean report, boolean lan, boolean hideWan, boolean check) {
        showHostReport = report;
        showLanIp = lan;
        hideWanIp = hideWan;
        checkServerStatus = check;
    }

    public static synchronized void load(Path directory) {
        file = directory.resolve("client.properties");
        Properties values = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream input = Files.newInputStream(file)) { values.load(input); }
            catch (Exception ignored) {}
        }
        showHostReport = Boolean.parseBoolean(values.getProperty("show-host-report", "true"));
        showLanIp = Boolean.parseBoolean(values.getProperty("show-lan-ip", "true"));
        hideWanIp = Boolean.parseBoolean(values.getProperty("hide-wan-ip", "false"));
        checkServerStatus = Boolean.parseBoolean(values.getProperty("check-server-status", "true"));
    }

    public static synchronized void save() {
        if (file == null) return;
        Properties values = new Properties();
        values.setProperty("show-host-report", Boolean.toString(showHostReport));
        values.setProperty("show-lan-ip", Boolean.toString(showLanIp));
        values.setProperty("hide-wan-ip", Boolean.toString(hideWanIp));
        values.setProperty("check-server-status", Boolean.toString(checkServerStatus));
        try {
            Path parent = file.getParent();
            if (parent != null) Files.createDirectories(parent);
            try (OutputStream output = Files.newOutputStream(file)) {
                values.store(output, "NMPF client preferences");
            }
        } catch (Exception ignored) {}
    }
}
