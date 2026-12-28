package net.minecraftforge.fml.client.event;

public class ConfigChangedEvent {
    public String modID;
    public String getModID() { return modID; }
    public static class OnConfigChangedEvent extends ConfigChangedEvent {
        public OnConfigChangedEvent(String modID) { this.modID=modID; }
    }
}
