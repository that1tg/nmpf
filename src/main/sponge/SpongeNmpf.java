package io.github.that1tg.nmpf.platform.sponge;

import com.google.inject.Inject;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import org.spongepowered.api.Server;
import org.spongepowered.api.command.Command;
import org.spongepowered.api.command.CommandCause;
import org.spongepowered.api.command.CommandCompletion;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.command.parameter.ArgumentReader;
import org.spongepowered.api.event.lifecycle.RegisterCommandEvent;
import org.spongepowered.plugin.PluginContainer;
import net.kyori.adventure.text.Component;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.spongepowered.api.config.ConfigDir;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.lifecycle.StartedEngineEvent;
import org.spongepowered.api.event.lifecycle.StoppingEngineEvent;
import org.spongepowered.plugin.builtin.jvm.Plugin;

@Plugin("nmpf")
public final class SpongeNmpf {
    @Inject @ConfigDir(sharedRoot = false) private Path directory;
    @Inject private PluginContainer pluginContainer;


    @Listener
    public void registerNmpfCommand(RegisterCommandEvent<Command.Raw> event) {
        Command.Raw command = new Command.Raw() {
            @Override public boolean canExecute(CommandCause cause) { return true; }
            @Override public List<CommandCompletion> complete(
                    CommandCause cause, ArgumentReader.Mutable arguments) {
                return Collections.emptyList();
            }
            @Override public Optional<Component> shortDescription(CommandCause cause) {
                return Optional.of(Component.text("NMPF port mapping controls"));
            }
            @Override public Optional<Component> extendedDescription(CommandCause cause) {
                return Optional.empty();
            }
            @Override public Component usage(CommandCause cause) {
                return Component.text("reload | port java set <port> | port <1-25> set <TCP|UDP> <port>");
            }
            @Override public CommandResult process(CommandCause cause, ArgumentReader.Mutable arguments) {
                String raw = arguments.remaining();
                String trimmed = raw == null ? "" : raw.trim();
                NmpfBootstrap.executeCommand(cause,
                        trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+"));
                return CommandResult.success();
            }
        };
        event.register(pluginContainer, command, "nmpf");
    }

    @Listener
    public void onServerStart(StartedEngineEvent<Server> event) {
        NmpfBootstrap.start(directory, null);
    }

    @Listener
    public void onServerStop(StoppingEngineEvent<Server> event) {
        NmpfBootstrap.stop();
    }
}