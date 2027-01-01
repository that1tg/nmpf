package io.github.that1tg.nmpf.platform.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;

public final class VelocityNmpf {
    @Inject @DataDirectory private Path directory;

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        NmpfBootstrap.start(directory, null);
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        NmpfBootstrap.stop();
    }
}