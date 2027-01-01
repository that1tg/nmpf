package io.github.that1tg.nmpf.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import net.minecraft.client.gui.screen.Screen;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class NmpfConfigScreenTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void exposesTwentyFiveGenericPortFieldsAndPersistsSharedConfig() throws Exception {
        Path directory = temporary.newFolder().toPath();
        String initial = "nmpf-enabled: true\n"
                + "close-ports-on-stop: false\n"
                + "gateway: '192.168.1.1'\n"
                + "protocol: 'pcp'\n"
                + "ports:\n  java: '25566'\n  tcp: '8100,8123'\n  udp: '19132,24454'\n"
                + "motd: \"Example server\"\n";
        Files.write(directory.resolve("config.txt"), initial.getBytes(StandardCharsets.UTF_8));
        NmpfRuntime.loadClientOptions(directory);

        assertTrue(NmpfConfigScreen.available());
        Screen parent = new Screen();
        Object screen = NmpfConfigScreen.create(parent, "net.minecraft.text.Text");
        assertNotNull(screen);

        ConfigBuilder builder = ConfigBuilder.lastCreated;
        assertNotNull(builder);
        assertSame(parent, builder.parent);
        assertEquals("NMPF Settings", builder.title.getString());
        assertEquals("General", builder.category.name.getString());
        assertNotNull(builder.savingRunnable);
        List<Object> entries = builder.category.entries;
        assertEquals("The screen should expose 25 generic TCP/UDP port slots", 33, entries.size());

        ConfigBuilder.BooleanEntry enabled = booleanEntry(entries, "Enable NMPF");
        assertTrue(enabled.initialValue);
        ConfigBuilder.BooleanEntry close = booleanEntry(entries, "Close ports on stop");
        assertFalse(close.initialValue);
        ConfigBuilder.StringEntry gateway = stringEntry(entries, "Gateway");
        assertEquals("192.168.1.1", gateway.initialValue);
        ConfigBuilder.StringEntry protocol = stringEntry(entries, "Protocol");
        assertEquals("pcp", protocol.initialValue);
        ConfigBuilder.StringEntry java = stringEntry(entries, "Listen port");
        assertEquals("25566", java.initialValue);

        assertEquals("TCP 8100", stringEntry(entries,
                "Additional port 1 (e.g., UDP 19132 or TCP 8100).").initialValue);
        assertEquals("TCP 8123", stringEntry(entries,
                "Additional port 2 (e.g., UDP 19132 or TCP 8100).").initialValue);
        assertEquals("UDP 19132", stringEntry(entries,
                "Additional port 3 (e.g., UDP 19132 or TCP 8100).").initialValue);
        assertEquals("UDP 24454", stringEntry(entries,
                "Additional port 4 (e.g., UDP 19132 or TCP 8100).").initialValue);
        assertEquals("Example server", stringEntry(entries, "MOTD line 1").initialValue);
        assertEquals("", stringEntry(entries, "MOTD line 2").initialValue);
        assertFalse(booleanEntry(entries, "Hide WAN IP").initialValue);

        enabled.saveConsumer.accept(Boolean.FALSE);
        close.saveConsumer.accept(Boolean.TRUE);
        gateway.saveConsumer.accept("10.0.0.1");
        protocol.saveConsumer.accept("upnp");
        java.saveConsumer.accept("25565");
        stringEntry(entries, "Additional port 1 (TCP 8100 or UDP 19132)")
                .saveConsumer.accept("TCP 8123");
        stringEntry(entries, "Additional port 2 (TCP 8100 or UDP 19132)")
                .saveConsumer.accept("UDP 19132");
        stringEntry(entries, "MOTD line 1").saveConsumer.accept("Custom MOTD");
        stringEntry(entries, "MOTD line 2 (blank keeps NMPF footer)")
                .saveConsumer.accept("Second custom line");
        booleanEntry(entries, "Hide WAN IP").saveConsumer.accept(Boolean.TRUE);
        builder.savingRunnable.run();

        String saved = new String(Files.readAllBytes(directory.resolve("config.txt")), StandardCharsets.UTF_8);
        assertTrue(saved.contains("nmpf-enabled: false"));
        assertTrue(saved.contains("close-ports-on-stop: true"));
        assertTrue(saved.contains("gateway: 10.0.0.1"));
        assertTrue(saved.contains("protocol: upnp"));
        assertTrue(saved.contains("java: '25565'"));
        assertTrue(saved.contains("tcp: '8123'"));
        assertTrue(saved.contains("udp: '19132,24454'"));
        assertTrue(saved.contains("motd: \"Custom MOTD\\nSecond custom line\""));
        assertFalse(saved.contains("Geyser"));
        assertFalse(saved.contains("Simple Voice Chat"));
        assertFalse(saved.contains("BlueMap"));
        assertEquals("4", new String(Files.readAllBytes(directory.resolve("client.cfg")), StandardCharsets.US_ASCII));
        assertEquals("Custom MOTD\nSecond custom line", NmpfRuntime.effectiveMotd());

        // Reopening the screen reloads config.txt rather than displaying stale static values.
        Files.write(directory.resolve("config.txt"),
                (saved.replace("java: '25565'", "java: '25567'")
                        .replace("motd: \"Custom MOTD\\nSecond custom line\"", "motd: \"Disk MOTD\""))
                        .getBytes(StandardCharsets.UTF_8));
        NmpfConfigScreen.create(parent, "net.minecraft.text.Text");
        entries = ConfigBuilder.lastCreated.category.entries;
        assertEquals("25567", stringEntry(entries, "Listen port").initialValue);
        assertEquals("Disk MOTD", stringEntry(entries, "MOTD line 1").initialValue);
        assertEquals("", stringEntry(entries, "MOTD line 2 (blank keeps NMPF footer)").initialValue);
        assertEquals("Disk MOTD\n§7This instance uses NMPF", NmpfRuntime.effectiveMotd());
    }

    @Test public void preservesAdditionalPortsBeyondTheTwentyFiveGuiFields() throws Exception {
        Path directory = temporary.newFolder().toPath();
        StringBuilder tcp = new StringBuilder();
        for (int port = 8000; port < 8026; port++) {
            if (tcp.length() > 0) tcp.append(',');
            tcp.append(port);
        }
        Files.write(directory.resolve("config.txt"),
                ("nmpf-enabled: true\nports:\n  java: '25565'\n  tcp: '" + tcp + "'\n  udp: ''\n")
                        .getBytes(StandardCharsets.UTF_8));
        NmpfRuntime.loadClientOptions(directory);
        assertEquals("TCP 8024", NmpfRuntime.getServicePortOption(24));
        assertTrue(NmpfRuntime.otherServicesOption.endsWith("TCP 8025"));
        NmpfRuntime.saveClientOptions();
        String saved = new String(Files.readAllBytes(directory.resolve("config.txt")), StandardCharsets.UTF_8);
        assertTrue(saved.contains("tcp: '" + tcp + "'"));
    }

    private static ConfigBuilder.BooleanEntry booleanEntry(List<Object> entries, String name) {
        for (Object entry : entries)
            if (entry instanceof ConfigBuilder.BooleanEntry
                    && name.equals(((ConfigBuilder.BooleanEntry) entry).name.getString()))
                return (ConfigBuilder.BooleanEntry) entry;
        fail("Missing boolean config entry: " + name);
        return null;
    }

    private static ConfigBuilder.StringEntry stringEntry(List<Object> entries, String name) {
        for (Object entry : entries)
            if (entry instanceof ConfigBuilder.StringEntry
                    && name.equals(((ConfigBuilder.StringEntry) entry).name.getString()))
                return (ConfigBuilder.StringEntry) entry;
        fail("Missing string config entry: " + name);
        return null;
    }
}
