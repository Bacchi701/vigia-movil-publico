package com.vigiamovil.core

/** Líneas de un informe de ejemplo de `src/test/resources/samples`. */
fun sample(name: String): Sequence<String> =
    checkNotNull(Thread.currentThread().contextClassLoader.getResourceAsStream("samples/$name")) { name }
        .bufferedReader()
        .readLines()
        .asSequence()

/** Un texto escrito dentro de la prueba, como líneas. */
fun text(content: String): Sequence<String> = content.trimIndent().lineSequence()
