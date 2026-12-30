# Room, Media3, Compose e Coil já trazem as próprias regras.
# Rede neural do karaokê: o código nativo procura as classes pelo nome.
-keep class ai.onnxruntime.** { *; }
# Abre o pacote do modelo de fala; os outros formatos da biblioteca não são usados.
-dontwarn org.apache.commons.compress.**
