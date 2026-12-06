# ProGuard rules for Stockfish Live Assistant
-keepattributes SourceFile,LineNumberTable
-keep class com.stockfishlive.assistant.model.** { *; }
-keep class com.stockfishlive.assistant.engine.** { *; }
-dontwarn kotlinx.coroutines.**
