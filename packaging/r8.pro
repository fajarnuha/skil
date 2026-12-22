# Names stay readable, so a stack trace from a release still makes sense.
-dontobfuscate
# Only remove unused code. R8's class merging breaks Compose: text fields fail to find PlatformParagraph.
-dontoptimize
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*

-keep class com.fajarnuha.skil.MainKt { public static void main(java.lang.String[]); }

# Skiko's native library looks these up by name.
-keep class org.jetbrains.skia.** { *; }
-keep class org.jetbrains.skiko.** { *; }
