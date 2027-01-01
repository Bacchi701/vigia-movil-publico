# Cambios

Cada versión tiene su etiqueta `vX.Y.Z` en git.

## 0.3.1 (30 de diciembre de 2026)

Correcciones menores, probadas en el teléfono salvo el informe cortado, que cubre un test.

- Un informe de procesador cortado vuelve a decir "no disponible".
- Un proceso aislado que no se encontraba a la primera se vuelve a buscar.
- La memoria media ya no atribuye ningún proceso por su nombre.

## 0.3.0 (30 de diciembre de 2026)

Funciones de control con Shizuku, probadas en el teléfono.

- Cerrar una app a la fuerza, quitarle permisos sensibles y restringirla en segundo plano.
- Conexiones abiertas por app, en Red.
- Procesador y memoria en vivo por app, en Equipo.
- Dar a Vigía sus permisos sin PC.

## 0.2.0 (25 de diciembre de 2026)

Vigía como administrador de tareas.

- Apps en marcha, con estado, memoria, procesos y servicios, y acceso a "Forzar detención".
- "Ahora mismo": quién usa la cámara o el micrófono, pide la ubicación o tiene sensores activados.
- Apps instaladas ordenadas por memoria, batería, datos, espacio o tiempo en pantalla, y las que no se abren
  hace 30 días. Desinstalar desde la ficha.
- Velocidad de red en vivo.
- Aviso cuando una app que ya estaba recibe permiso de cámara o micrófono.

## 0.1.0 (24 de diciembre de 2026)

Primera versión.

- Línea de tiempo de cámara, micrófono y ubicación, y último acceso a otros recursos.
- Apps y sus permisos, datos de red, batería, memoria, almacenamiento y protección del teléfono.
- Historial por app, por día y del estado del teléfono, con alertas.
- Copia del historial cifrada con contraseña, para exportar y restaurar.
