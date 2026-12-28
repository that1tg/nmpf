package io.github.that1tg.nmpf.platform.forge;

import net.minecraftforge.common.config.ConfigCategory;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;
import java.io.File;

final class ForgeLegacyClientConfig {
    private static Configuration configuration;
    private static Property hideWanIp;

    private ForgeLegacyClientConfig() {}

    private static synchronized void ensureLoaded(boolean defaultValue) {
        if (configuration==null) {
            configuration=new Configuration(new File("config","nmpf.cfg"));
            configuration.load();
        }
        if (hideWanIp==null) {
            hideWanIp=configuration.get(Configuration.CATEGORY_CLIENT,"hideWanIp",defaultValue,
                    "Hide the WAN IP address in the integrated-server owner report.");
            if (configuration.hasChanged()) configuration.save();
        }
    }

    static synchronized boolean load(boolean defaultValue) {
        ensureLoaded(defaultValue);
        return hideWanIp.getBoolean(defaultValue);
    }

    static synchronized Configuration configuration(boolean defaultValue) {
        ensureLoaded(defaultValue);
        return configuration;
    }

    static synchronized boolean saveAndRead() {
        ensureLoaded(false);
        configuration.save();
        return hideWanIp.getBoolean(false);
    }
}
