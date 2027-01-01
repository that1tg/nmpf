package io.github.that1tg.nmpf.bootstrap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.logging.Logger;
import java.util.zip.InflaterInputStream;

/** Loads the shared runtime from a compact nested JAR and bridges platform APIs. */
public final class NmpfBootstrap {
    private static final String RESOURCE = "META-INF/nmpf-runtime.jar.z";
    private static final String RUNTIME = "io.github.that1tg.nmpf.core.NmpfRuntime";
    private static volatile URLClassLoader runtimeLoader;
    private static Object activeRuntime;
    private static Path activeDirectory;
    private static Object activeServer;

    public static synchronized void start(Path directory, Object server) {
        if (directory == null) throw new IllegalArgumentException("NMPF directory is required");
        stop();
        try {
            Class<?> runtime = type(RUNTIME);
            Object instance = runtime.getConstructor(Path.class, Logger.class, Object.class)
                    .newInstance(directory, Logger.getLogger("NMPF"), server);
            activeDirectory = directory;
            activeServer = server;
            activeRuntime = instance;
            runtime.getMethod("start").invoke(instance);
        } catch (Exception error) {
            activeRuntime = null;
            activeDirectory = null;
            activeServer = null;
            throw failure("start", error);
        }
    }

    public static synchronized void stop() {
        Object current = activeRuntime;
        activeRuntime = null;
        activeDirectory = null;
        activeServer = null;
        if (current == null) return;
        try {
            current.getClass().getMethod("stop").invoke(current);
        } catch (Exception error) {
            throw failure("stop", error);
        }
    }

    /** Recreate the active runtime after force-removing its current router mappings. */
    public static synchronized boolean refresh() {
        Path directory = activeDirectory;
        Object server = activeServer;
        Object current = activeRuntime;
        if (directory == null || current == null) return false;
        activeRuntime = null;
        activeDirectory = null;
        activeServer = null;

        Exception cleanupFailure = null;
        try {
            current.getClass().getMethod("announceConfigurationRefresh").invoke(current);
        } catch (Exception ignored) {
            // Reporting is optional; cleanup and refresh must still proceed.
        }
        try {
            current.getClass().getMethod("stopAndUnmap").invoke(current);
        } catch (Exception error) {
            cleanupFailure = error;
        }

        try {
            start(directory, server);
        } catch (Exception startFailure) {
            if (cleanupFailure != null) startFailure.addSuppressed(cleanupFailure);
            throw failure("refresh", startFailure);
        }
        if (cleanupFailure != null) {
            System.err.println("[NMPF] Previous mappings could not all be removed before refresh: "
                    + cleanupFailure.getMessage());
        }
        return true;
    }

    /** Invoke any static runtime helper through one compact reflection bridge. */
    public static Object call(String className, String method, Class<?>[] types, Object... args) {
        try {
            java.lang.reflect.Method target = type(className).getDeclaredMethod(method, types);
            target.setAccessible(true);
            return target.invoke(null, args);
        } catch (Exception error) {
            throw failure("invoke " + method, error);
        }
    }

    public static boolean getBoolean(String className, String fieldName) {
        try {
            return type(className).getField(fieldName).getBoolean(null);
        } catch (Exception error) {
            throw failure("read " + fieldName, error);
        }
    }

    public static void setBoolean(String className, String fieldName, boolean value) {
        try {
            type(className).getField(fieldName).setBoolean(null, value);
        } catch (Exception error) {
            throw failure("update " + fieldName, error);
        }
    }

    public static String getString(String className, String fieldName) {
        try {
            Object value = type(className).getField(fieldName).get(null);
            return value == null ? "" : String.valueOf(value);
        } catch (Exception error) {
            throw failure("read " + fieldName, error);
        }
    }

    public static void setString(String className, String fieldName, String value) {
        try {
            type(className).getField(fieldName).set(null, value == null ? "" : value);
        } catch (Exception error) {
            throw failure("update " + fieldName, error);
        }
    }

    public static Object createNestedHandler(String name) {
        return createNestedHandler(name, new Class<?>[0]);
    }

    public static Object createNestedHandler(String name, Class<?>[] types, Object... args) {
        try {
            return type(name).getConstructor(types).newInstance(args);
        } catch (Exception error) {
            throw failure("create nested handler", error);
        }
    }

    public static Object invokeNested(Object handler, String name, Class<?>[] types, Object... args) {
        try {
            return handler.getClass().getMethod(name, types).invoke(handler, args);
        } catch (Exception error) {
            throw failure("invoke nested handler", error);
        }
    }

    public static Class<?> nestedClass(String name) {
        try {
            return type(name);
        } catch (Exception error) {
            throw failure("load nested class", error);
        }
    }


    public static void executeCommand(Object sender, String[] arguments) {
        Object current = activeRuntime;
        if (current == null) return;
        try {
            current.getClass().getMethod("executeCommand", Object.class, String[].class)
                    .invoke(current, sender, arguments == null ? new String[0] : arguments);
        } catch (Exception error) {
            throw failure("execute command", error);
        }
    }

    public static void registerServerCommands(Object server) {
        if (server == null) return;
        Object manager = invokeNoArgs(server, "getCommands", "getCommandManager",
                "getCommandHandler", "method_3738", "func_71187_D");
        if (manager == null) manager = server;
        Object dispatcher = invokeNoArgs(manager, "getDispatcher", "getCommandDispatcher");
        if (dispatcher == null && isBrigadierDispatcher(manager)) dispatcher = manager;
        if (dispatcher != null && registerBrigadierDispatcher(dispatcher)) {
            syncCommandTree(server, manager);
            return;
        }
        registerLegacyCommand(manager, server);
    }

    public static boolean registerBrigadierDispatcher(Object dispatcher) {
        if (dispatcher == null) return false;
        try {
            Object rootNode = dispatcher.getClass().getMethod("getRoot").invoke(dispatcher);
            Object existing = rootNode.getClass().getMethod("getChild", String.class).invoke(rootNode, "nmpf");
            if (existing != null) return true;
            ClassLoader loader = dispatcher.getClass().getClassLoader();
            Class<?> argumentType = Class.forName("com.mojang.brigadier.arguments.ArgumentType", false, loader);
            Class<?> commandType = Class.forName("com.mojang.brigadier.Command", false, loader);
            Class<?> literalType = Class.forName("com.mojang.brigadier.builder.LiteralArgumentBuilder", false, loader);
            Class<?> requiredType = Class.forName("com.mojang.brigadier.builder.RequiredArgumentBuilder", false, loader);
            Class<?> argumentBuilderType = Class.forName("com.mojang.brigadier.builder.ArgumentBuilder", false, loader);
            Class<?> stringType = Class.forName("com.mojang.brigadier.arguments.StringArgumentType", false, loader);
            Object greedy = stringType.getMethod("greedyString").invoke(null);
            Object root = literalType.getMethod("literal", String.class).invoke(null, "nmpf");
            root.getClass().getMethod("executes", commandType).invoke(root,
                    brigadierAction(commandType, stringType, false));
            Object argument = requiredType.getMethod("argument", String.class, argumentType)
                    .invoke(null, "args", greedy);
            argument.getClass().getMethod("executes", commandType).invoke(argument,
                    brigadierAction(commandType, stringType, true));
            root.getClass().getMethod("then", argumentBuilderType).invoke(root, argument);
            dispatcher.getClass().getMethod("register", literalType).invoke(dispatcher, root);
            return true;
        } catch (Exception error) {
            System.err.println("[NMPF] Could not register /nmpf: " + error.getMessage());
            return false;
        }
    }

    private static Object brigadierAction(Class<?> commandType, Class<?> stringType, boolean hasArguments) {
        return java.lang.reflect.Proxy.newProxyInstance(commandType.getClassLoader(),
                new Class<?>[] { commandType }, (proxy, method, args) -> {
                    if (!"run".equals(method.getName())) return 0;
                    Object context = args[0];
                    Object source = context.getClass().getMethod("getSource").invoke(context);
                    String raw = "";
                    if (hasArguments) {
                        Class<?> contextType = Class.forName("com.mojang.brigadier.context.CommandContext",
                                false, commandType.getClassLoader());
                        raw = String.valueOf(stringType.getMethod("getString", contextType, String.class)
                                .invoke(null, context, "args"));
                    }
                    executeCommand(source, splitArguments(raw));
                    return 1;
                });
    }

    private static String[] splitArguments(String raw) {
        String value = raw == null ? "" : raw.trim();
        return value.isEmpty() ? new String[0] : value.split("\\s+");
    }

    private static boolean isBrigadierDispatcher(Object value) {
        return value.getClass().getName().contains("CommandDispatcher")
                && hasMethod(value.getClass(), "register", 1);
    }

    private static void registerLegacyCommand(Object manager, Object server) {
        try {
            ClassLoader loader = server.getClass().getClassLoader();
            Class<?> commandType = Class.forName("net.minecraft.command.ICommand", false, loader);
            Object command = java.lang.reflect.Proxy.newProxyInstance(loader,
                    new Class<?>[] { commandType }, (proxy, method, args) -> {
                        String name = method.getName();
                        if ("getCommandName".equals(name)) return "nmpf";
                        if ("getCommandUsage".equals(name)) return "/nmpf";
                        if ("getCommandAliases".equals(name)) return java.util.Collections.emptyList();
                        if ("canCommandSenderUseCommand".equals(name)) return Boolean.TRUE;
                        if ("addTabCompletionOptions".equals(name)) return java.util.Collections.emptyList();
                        if ("isUsernameIndex".equals(name)) return Boolean.FALSE;
                        if ("compareTo".equals(name)) return 0;
                        if ("processCommand".equals(name) || "execute".equals(name)) {
                            Object sender = args[0];
                            String[] tokens = args.length > 1 && args[1] instanceof String[]
                                    ? (String[]) args[1] : new String[0];
                            executeCommand(sender, tokens);
                            return null;
                        }
                        Class<?> result = method.getReturnType();
                        if (result == boolean.class) return Boolean.FALSE;
                        if (result == int.class) return 0;
                        if (java.util.List.class.isAssignableFrom(result)) return java.util.Collections.emptyList();
                        if (java.util.Set.class.isAssignableFrom(result)) return java.util.Collections.emptySet();
                        return null;
                    });
            for (java.lang.reflect.Method method : manager.getClass().getMethods()) {
                if (!(method.getName().equals("registerCommand") || method.getName().equals("func_71560_a"))
                        || method.getParameterTypes().length != 1
                        || !method.getParameterTypes()[0].isInstance(command)) continue;
                method.invoke(manager, command);
                return;
            }
            throw new NoSuchMethodException("legacy command registration method");
        } catch (ClassNotFoundException unavailable) {
            System.err.println("[NMPF] This server did not expose a legacy command API.");
        } catch (Exception error) {
            System.err.println("[NMPF] Could not register legacy /nmpf: " + error.getMessage());
        }
    }

    private static void syncCommandTree(Object server, Object manager) {
        Object playerList = invokeNoArgs(server, "getPlayerList", "getPlayerManager", "method_3760");
        Object players = invokeNoArgs(playerList, "getPlayers", "method_14571");
        Object commands = invokeNoArgs(server, "getCommands", "getCommandManager");
        if (commands == null) commands = manager;
        if (!(players instanceof Iterable)) return;
        for (Object player : (Iterable<?>) players) {
            for (java.lang.reflect.Method method : commands.getClass().getMethods()) {
                if (!(method.getName().equals("sendCommands") || method.getName().equals("sendCommandTree"))
                        || method.getParameterTypes().length != 1
                        || !method.getParameterTypes()[0].isInstance(player)) continue;
                try { method.invoke(commands, player); }
                catch (Exception ignored) {}
                break;
            }
        }
    }

    private static Object invokeNoArgs(Object target, String... names) {
        if (target == null) return null;
        for (String name : names) try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (Exception ignored) {}
        return null;
    }

    private static boolean hasMethod(Class<?> type, String name, int count) {
        for (java.lang.reflect.Method method : type.getMethods())
            if (name.equals(method.getName()) && method.getParameterTypes().length == count) return true;
        return false;
    }

    private static Class<?> type(String name) throws IOException, ClassNotFoundException {
        return runtimeLoader().loadClass(name);
    }

    private static RuntimeException failure(String action, Exception error) {
        Throwable cause = error instanceof InvocationTargetException
                && ((InvocationTargetException) error).getCause() != null
                ? ((InvocationTargetException) error).getCause() : error;
        if (cause instanceof RuntimeException) return (RuntimeException) cause;
        return new IllegalStateException("Could not " + action + " the NMPF runtime", cause);
    }

    private static ClassLoader runtimeLoader() throws IOException {
        URLClassLoader current = runtimeLoader;
        if (current != null) return current;
        synchronized (NmpfBootstrap.class) {
            current = runtimeLoader;
            if (current != null) return current;
            InputStream resource = NmpfBootstrap.class.getClassLoader().getResourceAsStream(RESOURCE);
            if (resource == null) throw new IOException("Missing " + RESOURCE);
            File file = File.createTempFile("nmpf-runtime-", ".jar");
            file.deleteOnExit();
            try (InputStream input = new InflaterInputStream(resource);
                 FileOutputStream output = new FileOutputStream(file)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            } catch (IOException error) {
                file.delete();
                throw error;
            }
            current = new URLClassLoader(new URL[] { file.toURI().toURL() },
                    NmpfBootstrap.class.getClassLoader());
            runtimeLoader = current;
            return current;
        }
    }
}