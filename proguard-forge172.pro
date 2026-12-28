# Dedicated Forge 1.7.2 artifact. ASM 4.1 only understands Java 7 class files.
-target 1.7
-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,Signature,InnerClasses,EnclosingMethod,Exceptions
-repackageclasses a
-dontwarn

# FML discovers this entrypoint by its runtime @Mod annotation.
-keep class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf {
    *;
}

# The guiFactory value in @Mod is a class-name string, so keep this class name.
-keep class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory {
    *;
}

-keep class io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen {
    *;
}

-allowaccessmodification
-optimizeaggressively
-optimizationpasses 8
-mergeinterfacesaggressively
-overloadaggressively
