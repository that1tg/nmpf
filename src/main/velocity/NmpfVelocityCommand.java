package io.github.that1tg.nmpf.platform.velocity;

import com.velocitypowered.api.command.SimpleCommand;
import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;

/** Velocity command adapter; the shared runtime enforces nmpf.admin. */
public final class NmpfVelocityCommand implements SimpleCommand {
    @Override
    public void execute(Invocation invocation) {
        NmpfBootstrap.executeCommand(invocation.source(), invocation.arguments());
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return true;
    }
}
