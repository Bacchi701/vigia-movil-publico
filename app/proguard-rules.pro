# Los servicios y pantallas del manifest los conserva AGP. Aquí solo las líneas de los fallos.
-keepattributes SourceFile,LineNumberTable

# Shizuku crea el servicio de consola por su nombre, en otro proceso.
-keep class com.vigiamovil.shizuku.ControlService { <init>(); }
