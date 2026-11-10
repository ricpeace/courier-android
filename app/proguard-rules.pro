# Rules are supplied by the AndroidX libraries; org.json is part of Android.

# ML Kit (on-device AI) finds its component registrars by name and creates them by reflection.
# The library's own rule keeps the classes but, under R8 full mode, not their constructors, so
# Generation.getClient() failed with a NullPointerException in release builds.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
