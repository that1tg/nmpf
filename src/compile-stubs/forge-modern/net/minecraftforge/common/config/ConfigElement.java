package net.minecraftforge.common.config;

import net.minecraftforge.fml.client.config.IConfigElement;
import java.util.Collections;
import java.util.List;

public class ConfigElement implements IConfigElement {
    public ConfigElement(ConfigCategory category) {}
    public List<IConfigElement> getChildElements() { return Collections.emptyList(); }
}
