# Preserve all classes and member names that declare native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Found by its name, and only in a build that has themes from outside this project. See docs/scenes.md.
-keep class com.fskeyboard.ime.scene.ExtraScenes { public static ** INSTANCE; }

# The same for pets. See docs/pets.md.
-keep class com.fskeyboard.ime.pet.ExtraPets { public static ** INSTANCE; }

# And for what is sold of them. See docs/shop.md.
-keep class com.fskeyboard.ime.shop.ExtraShop { public static ** INSTANCE; }
