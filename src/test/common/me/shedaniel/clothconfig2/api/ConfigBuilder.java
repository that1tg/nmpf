package me.shedaniel.clothconfig2.api;

import java.util.function.Consumer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/**
 * Small test double for the Cloth Config API surface used by NmpfConfigScreen.
 * This class is test-only and is never included in the universal JAR.
 */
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

    public ConfigBuilder setParentScreen(Screen value) {
        parent = value;
        return this;
    }

    public ConfigBuilder setTitle(Text value) {
        title = value;
        return this;
    }

    public ConfigBuilder setSavingRunnable(Runnable value) {
        savingRunnable = value;
        return this;
    }

    public Category getOrCreateCategory(Text name) {
        category = new Category(name);
        return category;
    }

    public EntryBuilder entryBuilder() {
        entries = new EntryBuilder();
        return entries;
    }

    public Screen build() {
        return new Screen();
    }

    public static final class Category {
        public final Text name;
        public BooleanEntry entry;
        Category(Text name) { this.name = name; }
        public void addEntry(BooleanEntry value) { entry = value; }
    }

    public static final class EntryBuilder {
        public BooleanOption startBooleanToggle(Text name, boolean initialValue) {
            return new BooleanOption(name, initialValue);
        }
    }

    public static final class BooleanOption {
        public final Text name;
        public final boolean initialValue;
        public boolean defaultValue;
        public Consumer<Boolean> saveConsumer;
        BooleanOption(Text name, boolean initialValue) {
            this.name = name;
            this.initialValue = initialValue;
        }
        public BooleanOption setDefaultValue(boolean value) {
            defaultValue = value;
            return this;
        }
        public BooleanOption setSaveConsumer(Consumer<Boolean> value) {
            saveConsumer = value;
            return this;
        }
        public BooleanEntry build() {
            return new BooleanEntry(name, initialValue, defaultValue, saveConsumer);
        }
    }

    public static final class BooleanEntry {
        public final Text name;
        public final boolean initialValue;
        public final boolean defaultValue;
        public final Consumer<Boolean> saveConsumer;
        BooleanEntry(Text name, boolean initialValue, boolean defaultValue,
                     Consumer<Boolean> saveConsumer) {
            this.name = name;
            this.initialValue = initialValue;
            this.defaultValue = defaultValue;
            this.saveConsumer = saveConsumer;
        }
    }
}
