package io.github.that1tg.nmpf.platform.spongelegacy;

import com.google.inject.Inject;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import org.spongepowered.api.config.ConfigDir;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.command.spec.CommandSpec;
import org.spongepowered.api.command.args.GenericArguments;
import org.spongepowered.api.text.Text;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.game.state.GameStartedServerEvent;
import org.spongepowered.api.event.game.state.GameStoppingServerEvent;
import org.spongepowered.api.plugin.Plugin;
import org.spongepowered.api.plugin.PluginContainer;

/** SpongeAPI 7 entrypoint retained for SpongeVanilla and SpongeForge 1.12.2 servers. */
@Plugin(id = "nmpf", name = "NMPF", version = "1.0.0")
public final class SpongeLegacyNmpf {
    @Inject @ConfigDir(sharedRoot = false) private Path directory;
    @Inject private PluginContainer pluginContainer;

    @Listener
    public void onServerStart(GameStartedServerEvent event) {
        NmpfBootstrap.start(directory, null);
        registerNmpfCommand();
    }


    public void registerNmpfCommand() {
        CommandSpec command = CommandSpec.builder()
                .permission("nmpf.admin")
                .arguments(GenericArguments.optional(
                        GenericArguments.remainingJoinedStrings(Text.of("arguments"))))
                .executor((source, context) -> {
                    String raw = context.<String>getOne("arguments").orElse("");
                    String trimmed = raw.trim();
                    NmpfBootstrap.executeCommand(source,
                            trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+"));
                    return CommandResult.success();
                })
                .build();
        Sponge.getCommandManager().register(pluginContainer, command, "nmpf");
    }

    @Listener
    public void onServerStop(GameStoppingServerEvent event) {
        NmpfBootstrap.stop();
    }
}