# Room entities/DAOs are kept by Room's generated code; keep reflection metadata too.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep class androidx.room.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <init>(...);
}
# Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep JNI entry point for the offline Harper grammar bridge.
-keep class com.shohlabs.langlearn.domain.model.HarperGrammarBridge { *; }
