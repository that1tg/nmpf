package io.github.that1tg.nmpf.bootstrap;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.logging.Logger;
import java.util.zip.InflaterInputStream;

/** Starts the shared runtime from its compact class bundle. */
public final class NmpfBootstrap implements InvocationHandler {
    private static final String RESOURCE = "META-INF/nmpf-runtime.bin";
    private static final int RUNTIME = 0, LOG = 1, OPTIONS = 2;
    private static final int CONFIG_SCREEN = 3, FORGE_CONFIG = 4, FORGE_SCREEN = 5;
    private static volatile Object[] cachedData;
    private final BiConsumer<Integer, String> logSink;

    private NmpfBootstrap(BiConsumer<Integer, String> sink) {
        logSink = sink;
    }

    public static Object start(Path directory, Object server,
                               BiConsumer<Integer, String> logSink) {
        if (directory == null) throw new IllegalArgumentException("NMPF directory is required");
        try {
            Object[] data = data();
            String[] metadata = (String[]) data[0];
            ClassLoader loader = (ClassLoader) data[1];
            Class<?> runtime = loader.loadClass(metadata[RUNTIME]);
            Class<?> logType = loader.loadClass(metadata[LOG]);
            Object logger = Proxy.newProxyInstance(loader, new Class<?>[] { logType },
                    new NmpfBootstrap(logSink));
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

    public static void loadClientOptions(Path directory) {
        invoke(OPTIONS, "load", new Class<?>[] { Path.class }, directory);
    }

    public static void saveClientOptions() {
        invoke(OPTIONS, "save", new Class<?>[0]);
    }

    public static boolean hideWanIp() {
        try {
            Object[] data = data();
            Field field = ((ClassLoader) data[1]).loadClass(((String[]) data[0])[OPTIONS])
                    .getField("hideWanIp");
            return field.getBoolean(null);
        } catch (Exception error) {
            throw failure("read client options", error);
        }
    }

    public static void setHideWanIp(boolean value) {
        try {
            Object[] data = data();
            Field field = ((ClassLoader) data[1]).loadClass(((String[]) data[0])[OPTIONS])
                    .getField("hideWanIp");
            field.setBoolean(null, value);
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
            Object[] data = data();
            return ((ClassLoader) data[1]).loadClass(((String[]) data[0])[FORGE_SCREEN]);
        } catch (Exception error) {
            throw failure("load Forge config screen", error);
        }
    }

    public static Object createForgeConfigScreen(Object parent) {
        try {
            Class<?> screen = forgeConfigScreenClass();
            for (Constructor<?> constructor : screen.getConstructors()) {
                Class<?>[] parameters = constructor.getParameterTypes();
                if (parameters.length == 1 && parameters[0].isInstance(parent))
                    return constructor.newInstance(parent);
            }
            throw new NoSuchMethodException("Forge config screen parent constructor");
        } catch (Exception error) {
            throw failure("create Forge config screen", error);
        }
    }

    /** CI smoke test: load every platform-neutral class under full JVM verification. */
    public static int verifyRuntimeClasses() {
        try {
            Object[] data = data();
            String[] metadata = (String[]) data[0];
            @SuppressWarnings("unchecked")
            Map<String, byte[]> classes = (Map<String, byte[]>) data[2];
            int verified = 0;
            for (String name : classes.keySet()) {
                if (name.equals(metadata[CONFIG_SCREEN]) || name.equals(metadata[FORGE_CONFIG])
                        || name.equals(metadata[FORGE_SCREEN])) continue;
                Class.forName(name, false, (ClassLoader) data[1]);
                verified++;
            }
            return verified;
        } catch (Exception error) {
            throw failure("verify runtime bundle", error);
        }
    }

    private static Object invoke(int index, String method, Class<?>[] types, Object... args) {
        try {
            Object[] data = data();
            Class<?> type = ((ClassLoader) data[1]).loadClass(((String[]) data[0])[index]);
            return type.getMethod(method, types).invoke(null, args);
        } catch (Exception error) {
            throw failure("invoke " + method, error);
        }
    }

    private static Object invokeDeclared(int index, String method, Class<?>[] types, Object... args) {
        try {
            Object[] data = data();
            Class<?> type = ((ClassLoader) data[1]).loadClass(((String[]) data[0])[index]);
            Method target = type.getDeclaredMethod(method, types);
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

    private static Object[] data() throws IOException {
        Object[] current = cachedData;
        if (current != null) return current;
        synchronized (NmpfBootstrap.class) {
            current = cachedData;
            if (current != null) return current;
            InputStream resource = NmpfBootstrap.class.getClassLoader().getResourceAsStream(RESOURCE);
            if (resource == null) throw new IOException("Missing " + RESOURCE);
            try (DataInputStream input = new DataInputStream(new InflaterInputStream(resource))) {
                byte[] magic = new byte[8];
                input.readFully(magic);
                if (!"NMPFRT02".equals(new String(magic, StandardCharsets.US_ASCII)))
                    throw new IOException("Unsupported runtime bundle format");
                int metadataCount = input.readUnsignedShort();
                if (metadataCount != 6) throw new IOException("Invalid runtime metadata count");
                String[] metadata = new String[metadataCount];
                for (int i = 0; i < metadataCount; i++) metadata[i] = readString(input);
                int count = input.readUnsignedShort();
                if (count == 0) throw new IOException("The runtime bundle is empty");
                Map<String, byte[]> classes = new HashMap<String, byte[]>(count * 2);
                for (int i = 0; i < count; i++) {
                    String name = readString(input);
                    int length = input.readInt();
                    if (length < 8 || length > 4 * 1024 * 1024)
                        throw new IOException("Invalid class length for " + name);
                    byte[] bytes = new byte[length];
                    input.readFully(bytes);
                    if (classes.put(name, bytes) != null)
                        throw new IOException("Duplicate class " + name);
                }
                if (input.read() != -1) throw new IOException("Trailing data in runtime bundle");
                for (String name : metadata) {
                    if (!classes.containsKey(name))
                        throw new IOException("Missing runtime class " + name);
                }
                ClassLoader loader = new RuntimeClassLoader(
                        NmpfBootstrap.class.getClassLoader(), classes);
                current = new Object[] { metadata, loader, classes };
                cachedData = current;
                return current;
            }
        }
    }

    private static String readString(DataInputStream input) throws IOException {
        int length = input.readUnsignedShort();
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) {
        if ("log".equals(method.getName()) && args != null && args.length == 2) {
            int level = ((Integer) args[0]).intValue();
            String message = (String) args[1];
            if (logSink != null) logSink.accept(Integer.valueOf(level), message);
            else {
                Logger logger = Logger.getLogger("NMPF");
                if (level == 0) logger.info(message);
                else if (level == 1) logger.warning(message);
                else logger.severe(message);
            }
            return null;
        }
        if ("toString".equals(method.getName())) return "NMPF Log Bridge";
        if ("hashCode".equals(method.getName())) return Integer.valueOf(System.identityHashCode(proxy));
        if ("equals".equals(method.getName())) return Boolean.valueOf(proxy == args[0]);
        return null;
    }

    private static final class RuntimeClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes;
        RuntimeClassLoader(ClassLoader parent, Map<String, byte[]> classes) {
            super(parent);
            this.classes = classes;
        }
        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name);
            if (bytes == null) throw new ClassNotFoundException(name);
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}