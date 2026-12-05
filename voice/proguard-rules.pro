# JNI: native code looks these up by name.
-keep class io.github.namanwtf.kaon.voice.engine.WhisperNative { *; }
# Bound by the system / other apps by class name from the manifest and the add-on protocol.
-keep class io.github.namanwtf.kaon.voice.service.VoiceService
