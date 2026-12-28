package io.github.that1tg.nmpf.platform.forgemid;

import com.google.common.eventbus.Subscribe;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import java.util.function.Consumer;

/**
 * Forge 1.8-1.12 FML event-bus bridge. This class intentionally has no @Mod
 * annotation; ForgeNmpf is the single cross-generation mod entrypoint.
 */
public final class ForgeMidNmpf {
    private final Consumer<Object> started;
    private final Runnable stopping;

    public ForgeMidNmpf(Consumer<Object> started,Runnable stopping) {
        this.started=started;
        this.stopping=stopping;
    }

    @Subscribe
    public void onServerStarted(FMLServerStartedEvent event) {
        started.accept(event);
    }

    @Subscribe
    public void onServerStopping(FMLServerStoppingEvent event) {
        stopping.run();
    }
}
