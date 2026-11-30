-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# osmdroid: tile providers and overlays are partly found by reflection
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
