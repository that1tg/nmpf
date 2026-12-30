package io.github.that1tg.nmpf.core;

import java.lang.reflect.Method;

/** Shared optional Cloth Config UI for Fabric and Forge clients. */
public final class NmpfConfigScreen {
    private NmpfConfigScreen() {}

    public static boolean available() {
        try { Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder"); return true; }
        catch (Throwable ignored) { return false; }
    }

    public static Object create(Object parent,String textType) {
        try {
            Class<?> text=Class.forName(textType);
            Object builder=Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder")
                    .getMethod("create").invoke(null);
            call(builder,"setParentScreen",parent);
            call(builder,"setTitle",literal(text,"NMPF Client Settings"));
            call(builder,"setSavingRunnable",(Runnable)NmpfRuntime::saveClientOptions);
            Object category=call(builder,"getOrCreateCategory",literal(text,"General"));
            Object entries=call(builder,"entryBuilder");
            Object option=call(entries,"startBooleanToggle",
                    literal(text,"Hide WAN IP"),NmpfRuntime.hideWanIp);
            option=call(option,"setDefaultValue",false);
            option=call(option,"setSaveConsumer",
                    (java.util.function.Consumer<Boolean>)(value -> NmpfRuntime.hideWanIp=value));
            call(category,"addEntry",call(option,"build"));
            return call(builder,"build");
        } catch (Exception error) {
            throw new IllegalStateException("Unable to create NMPF settings screen",error);
        }
    }

    private static Object literal(Class<?> type,String value) throws Exception {
        for (String method:new String[]{"literal","of","method_30163","method_43470","method_10851"}) try {
            return type.getMethod(method,String.class).invoke(null,value);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException("Minecraft text literal factory");
    }

    private static Object call(Object target,String name,Object... args) throws Exception {
        for (Method method:target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterTypes().length!=args.length) continue;
            try { return method.invoke(target,args); }
            catch (IllegalArgumentException ignored) {}
        }
        throw new NoSuchMethodException(name);
    }
}
