package io.github.that1tg.nmpf.platform.sponge;

import com.google.inject.Inject;
import io.github.that1tg.nmpf.core.NmpfRuntime;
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
    private NmpfRuntime runtime;

    @Listener
    public void onServerStart(StartedEngineEvent<Server> event) {
        if (runtime == null) {
            runtime = new NmpfRuntime(directory, (level, message) -> {
                if (level == 0) logger.info(message);
                else if (level == 1) logger.warn(message);
                else logger.error(message);
            });
            runtime.start();
        }
    }

    @Listener
    public void onServerStop(StoppingEngineEvent<Server> event) {
        if (runtime != null) runtime.stop();
    }
}
