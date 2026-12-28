# The app is open source, so hiding names would only make crash reports harder to read.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Called from the PDF engine's native code.
-keep class com.shockwave.pdfium.** { *; }
