package io.github.that1tg.nmpf.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class NmpfClientOptions {
    public static volatile boolean showHostReport=true,hideWanIp=false;
    private static Path file;
    private NmpfClientOptions() {}

    public static synchronized void set(boolean report,boolean hideWan) {
        showHostReport=report; hideWanIp=hideWan;
    }

    public static synchronized void load(Path directory) {
        file=directory.resolve("client.cfg");
        try {
            int flags=Integer.parseInt(new String(Files.readAllBytes(file),StandardCharsets.US_ASCII).trim());
            showHostReport=(flags&1)!=0; hideWanIp=(flags&4)!=0;
        } catch (Exception ignored) {}
    }

    public static synchronized void save() {
        if (file==null) return;
        int flags=(showHostReport?1:0)|(hideWanIp?4:0);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file,Integer.toString(flags).getBytes(StandardCharsets.US_ASCII));
        } catch (Exception ignored) {}
    }
}
