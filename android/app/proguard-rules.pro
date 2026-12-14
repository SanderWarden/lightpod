# Regels voor R8 (verkleinen van de release-build).
# Media3, AndroidX en Kotlin-coroutines leveren hun eigen regels mee in hun bibliotheken.
# De app zelf gebruikt geen reflectie: JSON, SQLite en de RSS-lezer komen van Android zelf,
# en MainActivity en PlaybackService worden via het manifest gevonden. Extra keep-regels zijn
# daarom niet nodig.

# Leesbare regelnummers in een eventuele crashmelding, zonder de echte bestandsnamen.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
