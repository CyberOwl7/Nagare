package io.github.cyberowl7.nagare.core.data.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Something Nagare keeps was damaged, and what it went back to. */
@Serializable
data class Recovery(
    /** In words, as in "Your ... went back to". */
    val what: String,
    /** When the copy it went back to was made; null when no copy could be read, so it starts over. */
    val copyMadeAt: Long?,
)

/** What had to be recovered, until the user has been told. Kept in a file: it's written before there's any screen. */
class RecoveryLog(private val file: File) {
    private val _pending by lazy { MutableStateFlow(read()) }

    /** What the user hasn't been told yet. */
    val pending: Flow<List<Recovery>> = flow { emitAll(_pending) }.flowOn(Dispatchers.IO)

    @Synchronized
    fun add(recovery: Recovery) = set(_pending.value.filter { it.what != recovery.what } + recovery)

    /** The user was told. */
    @Synchronized
    fun dismiss() = set(emptyList())

    private fun set(recoveries: List<Recovery>) {
        _pending.value = recoveries
        runCatching { if (recoveries.isEmpty()) file.delete() else file.writeWhole(Json.encodeToString(serializer, recoveries).toByteArray()) }
    }

    private fun read(): List<Recovery> = runCatching { Json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())

    private companion object {
        val serializer = ListSerializer(Recovery.serializer())
    }
}
