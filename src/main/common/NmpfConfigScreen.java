package io.github.that1tg.nmpf.core;

import java.lang.reflect.Method;
import java.util.function.Consumer;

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
            call(builder,"setSavingRunnable",(Runnable)NmpfClientOptions::save);
            Object category=call(builder,"getOrCreateCategory",literal(text,"General"));
            Object entries=call(builder,"entryBuilder");
            toggle(category,entries,text,"Show host-only status report",
                    NmpfClientOptions.showHostReport,true,v -> NmpfClientOptions.showHostReport=v);
            toggle(category,entries,text,"Show LAN IP",
                    NmpfClientOptions.showLanIp,true,v -> NmpfClientOptions.showLanIp=v);
            toggle(category,entries,text,"Hide WAN IP",
                    NmpfClientOptions.hideWanIp,false,v -> NmpfClientOptions.hideWanIp=v);
            toggle(category,entries,text,"Check server reachability",
                    NmpfClientOptions.checkServerStatus,true,v -> NmpfClientOptions.checkServerStatus=v);
            return call(builder,"build");
        } catch (Exception error) {
            throw new IllegalStateException("Unable to create NMPF settings screen",error);
        }
    }

    private static void toggle(Object category,Object entries,Class<?> text,String label,
            boolean current,boolean initial,Consumer<Boolean> save) throws Exception {
        Object option=call(entries,"startBooleanToggle",literal(text,label),current);
        option=call(option,"setDefaultValue",initial);
        option=call(option,"setSaveConsumer",save);
        call(category,"addEntry",call(option,"build"));
    }

    private static Object literal(Class<?> type,String value) throws Exception {
        try { return type.getMethod("literal",String.class).invoke(null,value); }
        catch (NoSuchMethodException ignored) { return type.getMethod("of",String.class).invoke(null,value); }
    }

    private static Object call(Object target,String name,Object... args) throws Exception {
        for (Method method:target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterTypes().length!=args.length) continue;
            Class<?>[] types=method.getParameterTypes();
            boolean valid=true;
            for (int i=0;i<types.length;i++) {
                if (args[i]!=null && !types[i].isAssignableFrom(args[i].getClass())
                        && !(types[i]==boolean.class && args[i] instanceof Boolean)) { valid=false; break; }
            }
            if (valid) return method.invoke(target,args);
        }
        throw new NoSuchMethodException(name);
    }
}
