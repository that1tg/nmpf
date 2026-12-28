package io.github.that1tg.nmpf.platform.spongelegacy;

import com.google.inject.Inject;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.spongepowered.api.config.ConfigDir;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.game.state.GameStartedServerEvent;
import org.spongepowered.api.event.game.state.GameStoppingServerEvent;
import org.spongepowered.api.plugin.Plugin;

/** SpongeAPI 7 entrypoint retained for SpongeVanilla and SpongeForge 1.12.2 servers. */
@Plugin(id = "nmpf", name = "NMPF", version = "1.0.0")
public final class SpongeLegacyNmpf {
    @Inject private Logger logger;
    @Inject @ConfigDir(sharedRoot = false) private Path directory;
    private Object runtime;

    @Listener
    public void onServerStart(GameStartedServerEvent event) {
        if (runtime == null) {
            runtime = NmpfBootstrap.start(directory, null, (level, message) -> {
                if (level == 0) logger.info(message);
                else if (level == 1) logger.warn(message);
                else logger.error(message);
            });
        }
    }

    @Listener
    public void onServerStop(GameStoppingServerEvent event) {
        if (runtime != null) {
            NmpfBootstrap.stop(runtime);
            runtime = null;
        }
    }
}