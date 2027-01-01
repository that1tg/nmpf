package io.github.that1tg.nmpf.platform.fabric;

import io.github.that1tg.nmpf.bootstrap.NmpfBootstrap;
import java.nio.file.Path;
import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;

/** Fabric server and integrated-server lifecycle implementation. */
public final class FabricNmpfHandler {
    public FabricNmpfHandler() {
        FabricLoader loader=fabricLoader();
        Path directory=loader.getConfigDir().resolve("nmpf");
        NmpfBootstrap.call("io.github.that1tg.nmpf.core.NmpfRuntime", "loadClientOptions", new Class<?>[] { Path.class }, directory);
        if ("SERVER".equals(loader.getEnvironmentType().name())) {
            if (!registerDedicatedServerLifecycle(directory))
                NmpfBootstrap.start(directory, null);
            return;
        }
        Thread watcher=new Thread(() -> watchIntegratedServer(directory),"NMPF-Server-Watcher");
        watcher.setDaemon(true);
        watcher.start();
    }


    /** Register server lifecycle callbacks when Fabric API is installed. */
    private static boolean registerDedicatedServerLifecycle(Path directory) {
        try {
            ClassLoader loader = FabricNmpfHandler.class.getClassLoader();
            Class<?> events = Class.forName(
                    "net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents", false, loader);
            for (String eventName : new String[] {"SERVER_STARTED", "SERVER_STOPPING"}) {
                Object event = events.getField(eventName).get(null);
                Method register = null;
                for (Method method : event.getClass().getMethods()) {
                    if ("register".equals(method.getName()) && method.getParameterTypes().length == 1
                            && method.getParameterTypes()[0].isInterface()) {
                        register = method;
                        break;
                    }
                }
                if (register == null) return false;
                Class<?> callback = register.getParameterTypes()[0];
                Object listener = java.lang.reflect.Proxy.newProxyInstance(loader,
                        new Class<?>[] { callback }, (proxy, method, args) -> {
                            if (args != null && args.length > 0 && args[0] != null) {
                                if ("SERVER_STARTED".equals(eventName)) {
                                    Object server = args[0];
                                    NmpfBootstrap.start(directory, server);
                                    NmpfBootstrap.registerServerCommands(server);
                                } else {
                                    NmpfBootstrap.stop();
                                }
                            }
                            return null;
                        });
                register.invoke(event, listener);
            }
            return true;
        } catch (Throwable unavailable) {
            return false;
        }
    }

    private static FabricLoader fabricLoader() {
        try {
            return (FabricLoader)FabricLoader.class.getMethod("getInstance",(Class<?>[])null)
                    .invoke(null,(Object[])null);
        } catch (Exception error) {
            throw new Error();
        }
    }

    private static void watchIntegratedServer(Path directory) {
        Object active=null;
        while (!Thread.currentThread().isInterrupted()) {
            Object server=integratedServer();
            if (server!=active) {
                NmpfBootstrap.stop();
                if (server!=null) {
                    allowVanillaClientsWithoutXaero();
                    NmpfBootstrap.start(directory,server);
                    NmpfBootstrap.registerServerCommands(server);
                }
                active=server;
            }
            try { Thread.sleep(750L); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        }
        NmpfBootstrap.stop();
    }

    /**
     * Xaero's client HUD/map registries contain client-only metadata. Fabric API
     * otherwise disconnects vanilla clients when those registries are required
     * for synchronization. Mark only registries whose non-vanilla entries are
     * exclusively from Xaero; never relax registries used by gameplay mods.
     */
    private static void allowVanillaClientsWithoutXaero() {
        try {
            ClassLoader loader=FabricNmpfHandler.class.getClassLoader();
            Class<?> builtins=Class.forName("net.minecraft.core.registries.BuiltInRegistries",false,loader);
            java.lang.reflect.Field registryField=builtins.getField("REGISTRY");
            Object registryRoot=registryField.get(null);
            Object registryIds=invokeNoArgs(registryRoot,"keySet");
            if (!(registryIds instanceof Iterable)) return;

            Class<?> holderType=Class.forName(
                    "net.fabricmc.fabric.api.event.registry.RegistryAttributeHolder",false,loader);
            Class<?> attributeType=Class.forName(
                    "net.fabricmc.fabric.api.event.registry.RegistryAttribute",false,loader);
            @SuppressWarnings({"rawtypes","unchecked"})
            Object synced=Enum.valueOf((Class<? extends Enum>)attributeType.asSubclass(Enum.class),"SYNCED");
            @SuppressWarnings({"rawtypes","unchecked"})
            Object modded=Enum.valueOf((Class<? extends Enum>)attributeType.asSubclass(Enum.class),"MODDED");
            @SuppressWarnings({"rawtypes","unchecked"})
            Object optional=Enum.valueOf((Class<? extends Enum>)attributeType.asSubclass(Enum.class),"OPTIONAL");

            java.util.Set<String> xaeroNamespaces=new java.util.HashSet<String>();
            xaeroNamespaces.add("xaerominimap");
            xaeroNamespaces.add("xaeroworldmap");
            xaeroNamespaces.add("xaerolib");
            int marked=0;

            for (Object registryId:(Iterable<?>)registryIds) {
                Object registry=invokeCompatible(registryRoot,"getValue",registryId);
                if (!(registry instanceof Iterable)) continue;
                Object holder=invokeStaticCompatible(holderType,"get",registry);
                if (holder==null || !Boolean.TRUE.equals(invokeCompatible(holder,"hasAttribute",synced))
                        || !Boolean.TRUE.equals(invokeCompatible(holder,"hasAttribute",modded))) continue;

                java.util.Set<String> namespaces=new java.util.HashSet<String>();
                for (Object value:(Iterable<?>)registry) {
                    Object identifier=invokeCompatible(registry,"getKey",value);
                    if (identifier==null) continue;
                    Object namespace;
                    try { namespace=invokeNoArgs(identifier,"getNamespace"); }
                    catch (Exception unavailable) {
                        String id=String.valueOf(identifier);
                        int separator=id.indexOf(':');
                        namespace=separator<0?"minecraft":id.substring(0,separator);
                    }
                    String name=String.valueOf(namespace);
                    if (!"minecraft".equals(name)) namespaces.add(name);
                }

                if (!namespaces.isEmpty() && xaeroNamespaces.containsAll(namespaces)) {
                    invokeCompatible(holder,"addAttribute",optional);
                    marked++;
                }
            }
            if (marked>0)
                System.out.println("[NMPF] Marked "+marked+" Xaero-only Fabric registries optional for vanilla clients.");
        } catch (ClassNotFoundException unavailable) {
            // Fabric API is optional; NMPF must continue to work without it.
        } catch (Throwable error) {
            System.err.println("[NMPF] Could not adjust Xaero-only optional registries: "+error.getClass().getSimpleName());
        }
    }

    private static Object invokeStaticCompatible(Class<?> type,String name,Object argument) throws Exception {
        for (java.lang.reflect.Method method:type.getMethods()) {
            if (!name.equals(method.getName()) || !java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || method.getParameterTypes().length!=1
                    || !method.getParameterTypes()[0].isInstance(argument)) continue;
            return method.invoke(null,argument);
        }
        throw new NoSuchMethodException(name);
    }

    private static Object invokeCompatible(Object target,String name,Object argument) throws Exception {
        for (java.lang.reflect.Method method:target.getClass().getMethods()) {
            if (!name.equals(method.getName()) || method.getParameterTypes().length!=1
                    || !method.getParameterTypes()[0].isInstance(argument)) continue;
            return method.invoke(target,argument);
        }
        throw new NoSuchMethodException(name);
    }

    private static Object integratedServer() {
        String[] clientTypes={
                "net.minecraft.client.Minecraft",
                "net.minecraft.class_310",
                "net.minecraft.client.MinecraftClient"
        };
        for (String name:clientTypes) try {
            Class<?> type=Class.forName(name);
            Object client=invokeStatic(type,"getInstance","method_1551");
            if (client==null) continue;
            Object server=invokeNoArgs(client,"getSingleplayerServer","getServer","method_1576");
            if (server!=null) return server;
        } catch (ClassNotFoundException ignored) {
        } catch (Exception ignored) {
        }
        return null;
    }

    private static Object invokeStatic(Class<?> type,String... names) throws Exception {
        for (String name:names) try {
            return type.getMethod(name).invoke(null);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }

    private static Object invokeNoArgs(Object target,String... names) throws Exception {
        for (String name:names) try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }
}
