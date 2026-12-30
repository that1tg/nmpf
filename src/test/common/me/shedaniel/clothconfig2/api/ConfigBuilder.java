package me.shedaniel.clothconfig2.api;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** Small test double for the Cloth Config API surface used by NmpfConfigScreen. */
public final class ConfigBuilder {
    public static ConfigBuilder lastCreated;
    public Screen parent;
    public Text title;
    public Runnable savingRunnable;
    public Category category;
    public EntryBuilder entries;

    public static ConfigBuilder create() {
        lastCreated = new ConfigBuilder();
        return lastCreated;
    }

    public ConfigBuilder setParentScreen(Screen value) { parent = value; return this; }
    public ConfigBuilder setTitle(Text value) { title = value; return this; }
    public ConfigBuilder setSavingRunnable(Runnable value) { savingRunnable = value; return this; }
    public Category getOrCreateCategory(Text name) { category = new Category(name); return category; }
    public EntryBuilder entryBuilder() { entries = new EntryBuilder(); return entries; }
    public Screen build() { return new Screen(); }

    public static final class Category {
        public final Text name;
        public final List<Object> entries = new ArrayList<Object>();
        Category(Text name) { this.name = name; }
        public void addEntry(Object value) { entries.add(value); }
    }

    public static final class EntryBuilder {
        public BooleanOption startBooleanToggle(Text name, boolean initialValue) {
            return new BooleanOption(name, initialValue);
        }
        public StringOption startStrField(Text name, String initialValue) {
            return new StringOption(name, initialValue);
        }
    }

    public static final class BooleanOption {
        public final Text name;
        public final boolean initialValue;
        public boolean defaultValue;
        public Consumer<Boolean> saveConsumer;
        BooleanOption(Text name, boolean initialValue) { this.name = name; this.initialValue = initialValue; }
        public BooleanOption setDefaultValue(boolean value) { defaultValue = value; return this; }
        public BooleanOption setSaveConsumer(Consumer<Boolean> value) { saveConsumer = value; return this; }
        public BooleanEntry build() { return new BooleanEntry(name, initialValue, defaultValue, saveConsumer); }
    }

    public static final class BooleanEntry {
        public final Text name;
        public final boolean initialValue;
        public final boolean defaultValue;
        public final Consumer<Boolean> saveConsumer;
        BooleanEntry(Text name, boolean initialValue, boolean defaultValue, Consumer<Boolean> saveConsumer) {
            this.name = name; this.initialValue = initialValue; this.defaultValue = defaultValue;
            this.saveConsumer = saveConsumer;
        }
    }

    public static final class StringOption {
        public final Text name;
        public final String initialValue;
        public String defaultValue;
        public Consumer<String> saveConsumer;
        StringOption(Text name, String initialValue) { this.name = name; this.initialValue = initialValue; }
        public StringOption setDefaultValue(String value) { defaultValue = value; return this; }
        public StringOption setSaveConsumer(Consumer<String> value) { saveConsumer = value; return this; }
        public StringEntry build() { return new StringEntry(name, initialValue, defaultValue, saveConsumer); }
    }

    public static final class StringEntry {
        public final Text name;
        public final String initialValue;
        public final String defaultValue;
        public final Consumer<String> saveConsumer;
        StringEntry(Text name, String initialValue, String defaultValue, Consumer<String> saveConsumer) {
            this.name = name; this.initialValue = initialValue; this.defaultValue = defaultValue;
            this.saveConsumer = saveConsumer;
        }
    }
}
