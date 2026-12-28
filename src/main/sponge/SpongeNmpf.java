package io.github.that1tg.nmpf.platform.sponge;

import com.google.inject.Inject;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import org.apache.logging.log4j.Logger;
import org.spongepowered.api.Server;
import org.spongepowered.api.config.ConfigDir;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.lifecycle.StartedEngineEvent;
import org.spongepowered.api.event.lifecycle.StoppingEngineEvent;
import org.spongepowered.plugin.builtin.jvm.Plugin;

@Plugin("nmpf")
public final class SpongeNmpf {
    @Inject private Logger logger;
    @Inject @ConfigDir(sharedRoot = false) private Path directory;
    private Object runtime;

    @Listener
    public void onServerStart(StartedEngineEvent<Server> event) {
        if (runtime == null) {
            runtime = NmpfBootstrap.start(directory, null, (level, message) -> {
                if (level == 0) logger.info(message);
                else if (level == 1) logger.warn(message);
                else logger.error(message);
            });
        }
    }

    @Listener
    public void onServerStop(StoppingEngineEvent<Server> event) {
        if (runtime != null) {
            NmpfBootstrap.stop(runtime);
            runtime = null;
        }
    }
}