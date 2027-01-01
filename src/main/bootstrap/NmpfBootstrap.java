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