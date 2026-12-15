# Rules for the shrunk builds (release and shrunk), beside Android's own.

# ML Kit finds its parts by the names in its manifest and makes each with its constructor of no arguments, by
# reflection. R8's full mode keeps a kept class without its constructors unless they are named, and the shrunk build
# then said "Translation could not start on this phone": their constructors are kept here.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
-keep class * implements com.google.firebase.components.ComponentRegistrar

# Libri's own names and line numbers kept, so a crash log copied from a phone reads without a mapping file: its classes
# and functions as they are written, each with its file and line. The code is still shrunk and optimized.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
