package io.github.that1tg.nmpf.platform.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import org.slf4j.Logger;

public final class VelocityNmpf {
    @Inject private Logger logger;
    @Inject @DataDirectory private Path directory;
    private Object runtime;

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        runtime = NmpfBootstrap.start(directory, null, (level, message) -> {
            if (level == 0) logger.info(message);
            else if (level == 1) logger.warn(message);
            else logger.error(message);
        });
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (runtime != null) {
            NmpfBootstrap.stop(runtime);
            runtime = null;
        }
    }
}