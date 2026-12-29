# The app is open source, so hiding names would only make crash reports harder to read.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Called from the PDF engine's native code.
-keep class com.shockwave.pdfium.** { *; }

# An optional decoder for a rare kind of picture. ShelfLink only reads the text with this library,
# and PDFium draws the pages.
-dontwarn com.gemalto.jp2.**
