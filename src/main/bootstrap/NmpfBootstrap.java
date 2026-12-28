package io.github.that1tg.nmpf.bootstrap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;
import java.util.zip.InflaterInputStream;

/** Loads the shared runtime from a compact nested JAR and bridges platform APIs. */
public final class NmpfBootstrap implements InvocationHandler {
    private static final String RESOURCE = "META-INF/nmpf-runtime.jar.z";
    private static final String RUNTIME = "io.github.that1tg.nmpf.core.NmpfRuntime";
    private static final String LOG = RUNTIME + "$Log";
    private static final String OPTIONS = "io.github.that1tg.nmpf.core.NmpfClientOptions";
    private static final String CONFIG_SCREEN = "io.github.that1tg.nmpf.core.NmpfConfigScreen";
    private static final String FORGE_CONFIG = "io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig";
    private static final String FORGE_SCREEN = "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen";
    private static volatile URLClassLoader runtimeLoader;

    private NmpfBootstrap() { }

    public static Object start(Path directory, Object server) {
        if (directory == null) throw new IllegalArgumentException("NMPF directory is required");
        try {
            ClassLoader loader = runtimeLoader();
            Class<?> runtime = loader.loadClass(RUNTIME);
            Class<?> logType = loader.loadClass(LOG);
            Object logger = Proxy.newProxyInstance(loader, new Class<?>[] { logType },
                    new NmpfBootstrap());
            Constructor<?> constructor = runtime.getConstructor(Path.class, logType, Object.class);
            Object instance = constructor.newInstance(directory, logger, server);
            runtime.getMethod("start").invoke(instance);
            return instance;
        } catch (Exception error) {
            throw failure("start", error);
        }
    }

    public static void stop(Object runtime) {
        if (runtime == null) return;
        try {
            runtime.getClass().getMethod("stop").invoke(runtime);
        } catch (Exception error) {
            throw failure("stop", error);
        }
    }

    /** Instantiate an adapter helper from the nested runtime archive. */
    public static Object createNestedHandler(String className) {
        return createNestedHandler(className, new Class<?>[0]);
    }

    /** Instantiate a nested handler whose constructor accepts platform API objects. */
    public static Object createNestedHandler(String className, Class<?>[] parameterTypes,
                                             Object... arguments) {
        try {
            return type(className).getConstructor(parameterTypes).newInstance(arguments);
        } catch (Exception error) {
            throw failure("create nested handler " + className, error);
        }
    }

    /** Invoke a platform-facing method on an object loaded from the nested archive. */
    public static Object invokeNested(Object handler, String name, Class<?>[] parameterTypes,
                                      Object... arguments) {
        try {
            return handler.getClass().getMethod(name, parameterTypes).invoke(handler, arguments);
        } catch (Exception error) {
            throw failure("invoke nested handler method " + name, error);
        }
    }

    public static void loadClientOptions(Path directory) {
        invoke(OPTIONS, "load", new Class<?>[] { Path.class }, directory);
    }

    public static void saveClientOptions() {
        invoke(OPTIONS, "save", new Class<?>[0]);
    }

    public static boolean hideWanIp() {
        try {
            return type(OPTIONS).getField("hideWanIp").getBoolean(null);
        } catch (Exception error) {
            throw failure("read client options", error);
        }
    }

    public static void setHideWanIp(boolean value) {
        try {
            type(OPTIONS).getField("hideWanIp").setBoolean(null, value);
        } catch (Exception error) {
            throw failure("update client options", error);
        }
    }

    public static boolean clientConfigAvailable() {
        return Boolean.TRUE.equals(invoke(CONFIG_SCREEN, "available", new Class<?>[0]));
    }

    public static Object createClientConfigScreen(Object parent, String textType) {
        return invoke(CONFIG_SCREEN, "create",
                new Class<?>[] { Object.class, String.class }, parent, textType);
    }

    public static boolean loadForgeClientConfig(boolean defaultValue) {
        return Boolean.TRUE.equals(invokeDeclared(FORGE_CONFIG, "load",
                new Class<?>[] { boolean.class }, Boolean.valueOf(defaultValue)));
    }

    public static Object forgeClientConfiguration(boolean defaultValue) {
        return invokeDeclared(FORGE_CONFIG, "configuration",
                new Class<?>[] { boolean.class }, Boolean.valueOf(defaultValue));
    }

    public static boolean saveForgeClientConfig() {
        return Boolean.TRUE.equals(invokeDeclared(FORGE_CONFIG, "saveAndRead", new Class<?>[0]));
    }

    public static Class<?> forgeConfigScreenClass() {
        try {
            return type(FORGE_SCREEN);
        } catch (Exception error) {
            throw failure("load Forge config screen", error);
        }
    }

    public static Object createForgeConfigScreen(Object parent) {
        try {
            return forgeConfigScreenClass().getConstructors()[0].newInstance(parent);
        } catch (Exception error) {
            throw failure("create Forge config screen", error);
        }
    }

    /** Resolve a class that is shipped in the nested runtime archive. */
    public static Class<?> nestedClass(String name) {
        try {
            return type(name);
        } catch (Exception error) {
            throw failure("load nested class", error);
        }
    }

    private static Class<?> type(String name) throws ClassNotFoundException, IOException {
        return runtimeLoader().loadClass(name);
    }

    private static Object invoke(String className, String method, Class<?>[] types, Object... args) {
        try {
            return type(className).getMethod(method, types).invoke(null, args);
        } catch (Exception error) {
            throw failure("invoke " + method, error);
        }
    }

    private static Object invokeDeclared(String className, String method,
                                         Class<?>[] types, Object... args) {
        try {
            Method target = type(className).getDeclaredMethod(method, types);
            target.setAccessible(true);
            return target.invoke(null, args);
        } catch (Exception error) {
            throw failure("invoke " + method, error);
        }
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

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) {
        if ("log".equals(method.getName()) && args != null && args.length == 2) {
            int level = ((Integer) args[0]).intValue();
            String message = (String) args[1];
            Logger logger = Logger.getLogger("NMPF");
            if (level == 0) logger.info(message);
            else if (level == 1) logger.warning(message);
            else logger.severe(message);
            return null;
        }
        return null;
    }
}