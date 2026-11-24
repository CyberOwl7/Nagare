package io.github.cyberowl7.nagare.core.sources

fun resource(name: String): String =
    requireNotNull(object {}.javaClass.classLoader.getResource(name)) { "missing test resource $name" }.readText()
