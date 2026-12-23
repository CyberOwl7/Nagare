package io.github.cyberowl7.nagare.ui

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.lang.reflect.Modifier
import org.junit.Test

/** app/compose-stability.conf: Compose doesn't draw again what shows one of these classes unless it's unequal, so none may change. */
class StableClassesTest {
    @Test fun `the classes promised to Compose exist and hold only vals`() {
        val names = File("compose-stability.conf").readLines().filter { it.startsWith("io.github") && !it.endsWith("*") }
        assertThat(names).isNotEmpty()
        val changing = names.flatMap { name ->
            Class.forName(name).declaredFields.filter { !Modifier.isStatic(it.modifiers) && !Modifier.isFinal(it.modifiers) }.map { "$name.${it.name}" }
        }
        assertThat(changing).isEmpty()
    }
}
