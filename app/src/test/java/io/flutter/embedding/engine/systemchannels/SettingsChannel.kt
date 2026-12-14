package io.flutter.embedding.engine.systemchannels

/** Minimal Flutter embedding API used to exercise the runtime text-scale hook on the JVM. */
class SettingsChannel {
    class MessageBuilder {
        fun setTextScaleFactor(scale: Float): Float = scale
    }
}
