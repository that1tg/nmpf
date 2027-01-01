package io.github.that1tg.nmpf.platform.bungeecord;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.plugin.Command;

/** BungeeCord command adapter for the shared NMPF command parser. */
public final class NmpfBungeeCommand extends Command {
    public NmpfBungeeCommand() {
        super("nmpf", "nmpf.admin");
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        NmpfBootstrap.executeCommand(sender, args);
    }
}
