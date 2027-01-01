package net.minecraft.text;

/** Minimal Minecraft Text stub used only by the Cloth Config unit test. */
public final class Text {
    private final String value;
    private Text(String value) { this.value = value; }
    public static Text literal(String value) { return new Text(value); }
    public String getString() { return value; }
    @Override public String toString() { return value; }
}
