package net.minecraftforge.common.config;

import java.io.File;

public class Configuration {
    public static final String CATEGORY_CLIENT="client";
    public Configuration(File file) {}
    public void load() {}
    public void save() {}
    public boolean hasChanged() { return false; }
    public Property get(String category,String key,boolean defaultValue,String comment) { return new Property(); }
    public Property get(String category,String key,String defaultValue,String comment) { return new Property(); }
    public ConfigCategory getCategory(String category) { return new ConfigCategory(); }
}
