package io.github.that1tg.nmpf.platform.sponge;

import com.google.inject.Inject;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import org.spongepowered.api.Server;
import org.spongepowered.api.config.ConfigDir;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.lifecycle.StartedEngineEvent;
import org.spongepowered.api.event.lifecycle.StoppingEngineEvent;
import org.spongepowered.plugin.builtin.jvm.Plugin;

@Plugin("nmpf")
public final class SpongeNmpf {
    @Inject @ConfigDir(sharedRoot = false) private Path directory;

    @Listener
    public void onServerStart(StartedEngineEvent<Server> event) {
        NmpfBootstrap.start(directory, null);
    }

    @Listener
    public void onServerStop(StoppingEngineEvent<Server> event) {
        NmpfBootstrap.stop();
    }
}