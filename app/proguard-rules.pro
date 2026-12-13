# Concerto has no reflection and no serialization library, so R8 needs very little help.
# Activities, the provider and the application class named in the manifest are kept automatically.

# Plugin apps talk to Concerto through intents and extras, not through classes, so nothing to keep there.

# Keep readable stack traces in crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
