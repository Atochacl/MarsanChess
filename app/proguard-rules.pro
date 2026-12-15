# Marsan Chess — ProGuard / R8

# Modelos de datos (Room) y motor: se conservan completos.
# Los enums se guardan por NOMBRE en la base de datos (GameResult, GameMode...),
# así que no deben ofuscarse.
-keep class com.marsan.chess.data.** { *; }
-keep class com.marsan.chess.engine.** { *; }

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# General
-keepattributes Signature
-keepattributes *Annotation*
