package io.github.that1tg.nmpf.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import net.minecraft.client.gui.screen.Screen;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class NmpfConfigScreenTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void hideWanIpToggleBuildsAndPersistsThroughClothConfig() throws Exception {
        Path directory = temporary.newFolder().toPath();
        NmpfClientOptions.hideWanIp = false;
        NmpfClientOptions.load(directory);

        assertTrue("Cloth Config test API should be available", NmpfConfigScreen.available());
        Screen parent = new Screen();
        Object screen = NmpfConfigScreen.create(parent, "net.minecraft.text.Text");
        assertNotNull(screen);

        ConfigBuilder first = ConfigBuilder.lastCreated;
        assertNotNull(first);
        assertSame(parent, first.parent);
        assertEquals("NMPF Client Settings", first.title.getString());
        assertEquals("General", first.category.name.getString());
        assertEquals("Hide WAN IP", first.category.entry.name.getString());
        assertFalse(first.category.entry.initialValue);
        assertFalse(first.category.entry.defaultValue);
        assertNotNull(first.category.entry.saveConsumer);
        assertNotNull(first.savingRunnable);

        first.category.entry.saveConsumer.accept(Boolean.TRUE);
        assertTrue(NmpfClientOptions.hideWanIp);
        assertFalse("The toggle callback should not write before Save", Files.exists(directory.resolve("client.cfg")));
        first.savingRunnable.run();
        assertEquals("4", new String(Files.readAllBytes(directory.resolve("client.cfg")), StandardCharsets.US_ASCII));

        NmpfClientOptions.hideWanIp = false;
        NmpfClientOptions.load(directory);
        assertTrue("Saved WAN privacy preference should load", NmpfClientOptions.hideWanIp);

        NmpfConfigScreen.create(parent, "net.minecraft.text.Text");
        ConfigBuilder second = ConfigBuilder.lastCreated;
        assertTrue("The next screen should reflect the saved value", second.category.entry.initialValue);
        second.category.entry.saveConsumer.accept(Boolean.FALSE);
        second.savingRunnable.run();
        assertFalse(NmpfClientOptions.hideWanIp);
        assertEquals("0", new String(Files.readAllBytes(directory.resolve("client.cfg")), StandardCharsets.US_ASCII));
    }
}
