# Shrink the unused desktop Bundletool commands while retaining readable class names.
-dontobfuscate

# The full protobuf runtime finds generated accessors by reflection.
-keepclassmembers class com.android.bundle.** extends com.google.protobuf.GeneratedMessageV3 {
    public <methods>;
}
-keepclassmembers class com.android.bundle.** extends com.google.protobuf.GeneratedMessageV3$Builder {
    public <methods>;
}
-keepclassmembers enum com.android.bundle.** implements com.google.protobuf.ProtocolMessageEnum {
    public <methods>;
}
