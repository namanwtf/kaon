# R8/ProGuard rules for Kaon
-keep class ai.onnxruntime.** { *; }

# Keep the NAMES of Kaon's own classes (they are still shrunk and optimised). tools/privacy_check.py reads the finished APK's dex
# to prove that only the updater package touches network classes and that the keyboard's classes never reach the updater; it
# needs the real class names for that, and fails when it finds none. This costs a few kilobytes of names.
-keepnames class io.github.namanwtf.kaon.**
