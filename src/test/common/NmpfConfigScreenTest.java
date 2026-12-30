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

    @Test public void screenExposesEveryConfigOptionAndPersistsValues() throws Exception {
        Path directory = temporary.newFolder().toPath();
        String initial = "close-ports-on-stop: false\n"
                + "gateway: '192.168.1.1'\n"
                + "protocol: 'pcp'\n"
                + "ports:\n  java: '25566'\n  geyser: '19132'\n"
                + "other-services: 'UDP 24454 Simple Voice Chat; TCP 8100 BlueMap'\n";
        Files.write(directory.resolve("config.txt"), initial.getBytes(StandardCharsets.UTF_8));
        NmpfRuntime.loadClientOptions(directory);

        assertTrue("Cloth Config test API should be available", NmpfConfigScreen.available());
        Screen parent = new Screen();
        Object screen = NmpfConfigScreen.create(parent, "net.minecraft.text.Text");
        assertNotNull(screen);

        ConfigBuilder builder = ConfigBuilder.lastCreated;
        assertNotNull(builder);
        assertSame(parent, builder.parent);
        assertEquals("NMPF Client Settings", builder.title.getString());
        assertEquals("General", builder.category.name.getString());
        assertNotNull(builder.savingRunnable);
        List<Object> entries = builder.category.entries;
        assertEquals("The screen should include every config.txt option plus WAN privacy", 8, entries.size());

        ConfigBuilder.BooleanEntry enabled = booleanEntry(entries, "Enable NMPF");
        assertTrue(enabled.initialValue);
        assertTrue(enabled.defaultValue);
        assertNotNull(enabled.saveConsumer);

        ConfigBuilder.BooleanEntry close = booleanEntry(entries, "Close ports on stop");
        assertFalse(close.initialValue);
        assertTrue(close.defaultValue);
        assertNotNull(close.saveConsumer);

        ConfigBuilder.StringEntry gateway = stringEntry(entries, "Gateway");
        assertEquals("192.168.1.1", gateway.initialValue);
        ConfigBuilder.StringEntry protocol = stringEntry(entries, "Protocol");
        assertEquals("pcp", protocol.initialValue);
        ConfigBuilder.StringEntry java = stringEntry(entries, "Java port");
        assertEquals("25566", java.initialValue);
        ConfigBuilder.StringEntry geyser = stringEntry(entries, "Geyser port");
        assertEquals("19132", geyser.initialValue);
        ConfigBuilder.StringEntry other = stringEntry(entries, "Other services (PROTO PORT NAME; ...)");
        assertEquals("UDP 24454 Simple Voice Chat; TCP 8100 BlueMap", other.initialValue);
        ConfigBuilder.BooleanEntry hide = booleanEntry(entries, "Hide WAN IP");
        assertFalse(hide.initialValue);

        enabled.saveConsumer.accept(Boolean.FALSE);
        close.saveConsumer.accept(Boolean.TRUE);
        gateway.saveConsumer.accept("10.0.0.1");
        protocol.saveConsumer.accept("upnp");
        java.saveConsumer.accept("25565");
        geyser.saveConsumer.accept("19132");
        other.saveConsumer.accept("UDP 24454 Simple Voice Chat; TCP 8100 BlueMap; TCP 8123 Test Web");
        hide.saveConsumer.accept(Boolean.TRUE);
        builder.savingRunnable.run();

        String saved = new String(Files.readAllBytes(directory.resolve("config.txt")), StandardCharsets.UTF_8);
        assertTrue(saved.contains("enabled: false"));
        assertTrue(saved.contains("close-ports-on-stop: true"));
        assertTrue(saved.contains("gateway: '10.0.0.1'"));
        assertTrue(saved.contains("protocol: 'upnp'"));
        assertTrue(saved.contains("java: '25565'"));
        assertTrue(saved.contains("geyser: '19132'"));
        assertTrue(saved.contains("other-services: 'UDP 24454 Simple Voice Chat; TCP 8100 BlueMap; TCP 8123 Test Web'"));
        assertEquals("4", new String(Files.readAllBytes(directory.resolve("client.cfg")), StandardCharsets.US_ASCII));

        NmpfRuntime.loadClientOptions(directory);
        assertFalse(NmpfRuntime.enabledOption);
        assertTrue(NmpfRuntime.closePortsOnStopOption);
        assertEquals("10.0.0.1", NmpfRuntime.gatewayOption);
        assertEquals("upnp", NmpfRuntime.protocolOption);
        assertEquals("25565", NmpfRuntime.javaPortOption);
        assertEquals("19132", NmpfRuntime.geyserPortOption);
        assertEquals("UDP 24454 Simple Voice Chat; TCP 8100 BlueMap; TCP 8123 Test Web",
                NmpfRuntime.otherServicesOption);
        assertTrue(NmpfRuntime.hideWanIp);
    }

    @Test public void migratesLegacyMultipleTcpAndUdpPortsIntoPrimaryAndOtherServices() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Files.write(directory.resolve("config.txt"),
                ("close-ports-on-stop: true\n"
                + "gateway: automatic\nprotocol: automatic\n"
                + "tcp: '25565,25560'\n"
                + "udp: '19132,19131'\n").getBytes(StandardCharsets.UTF_8));
        NmpfRuntime.loadClientOptions(directory);
        assertEquals("25565", NmpfRuntime.javaPortOption);
        assertEquals("19132", NmpfRuntime.geyserPortOption);
        assertTrue(NmpfRuntime.otherServicesOption.contains("UDP 24454 Simple Voice Chat"));
        assertTrue(NmpfRuntime.otherServicesOption.contains("TCP 8100 BlueMap"));
        assertTrue(NmpfRuntime.otherServicesOption.contains("TCP 25560 Legacy TCP service"));
        assertTrue(NmpfRuntime.otherServicesOption.contains("UDP 19131 Legacy UDP service"));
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
