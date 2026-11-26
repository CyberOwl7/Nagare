package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.ListImport.Mode
import org.junit.Test

class ListImportTest {
    private fun e(id: Int, status: ListStatus, progress: Int, updatedAt: Long = 0, score: Double? = null) =
        LibraryEntry(id, status, progress, score, updatedAt)

    @Test
    fun `merge adds missing shows and moves entries forward, never back`() {
        val local = listOf(
            e(1, ListStatus.CURRENT, 5), // AniList is ahead
            e(2, ListStatus.CURRENT, 9), // local is ahead
            e(3, ListStatus.PLANNING, 0, updatedAt = 10), // same progress, AniList newer
            e(4, ListStatus.CURRENT, 2), // not on AniList
        )
        val remote = listOf(
            e(1, ListStatus.CURRENT, 7),
            e(2, ListStatus.CURRENT, 4),
            e(3, ListStatus.DROPPED, 0, updatedAt = 20),
            e(5, ListStatus.COMPLETED, 12),
        )
        val plan = ListImport.plan(local, remote, Mode.MERGE)
        assertThat(plan.upserts.map { it.anilistId to it.progress }).containsExactly(1 to 7, 3 to 0, 5 to 12)
        assertThat(plan.upserts.first { it.anilistId == 3 }.status).isEqualTo(ListStatus.DROPPED)
        assertThat(plan.deletes).isEmpty()
        assertThat(plan.added).isEqualTo(1)
        assertThat(plan.updated).isEqualTo(2)
    }

    @Test
    fun `merge keeps a local score AniList doesn't have`() {
        val plan = ListImport.plan(listOf(e(1, ListStatus.CURRENT, 1, score = 8.0)), listOf(e(1, ListStatus.CURRENT, 3)), Mode.MERGE)
        assertThat(plan.upserts.single().score).isEqualTo(8.0)
    }

    @Test
    fun `replace copies the AniList list exactly`() {
        val local = listOf(e(1, ListStatus.CURRENT, 9), e(2, ListStatus.CURRENT, 2), e(3, ListStatus.PAUSED, 1))
        val remote = listOf(e(1, ListStatus.CURRENT, 4), e(3, ListStatus.PAUSED, 1))
        val plan = ListImport.plan(local, remote, Mode.REPLACE)
        assertThat(plan.upserts.map { it.anilistId to it.progress }).containsExactly(1 to 4)
        assertThat(plan.deletes).containsExactly(2)
        assertThat(plan.changed).isEqualTo(2)
    }

    @Test
    fun `nothing changes when the lists already match`() {
        val list = listOf(e(1, ListStatus.CURRENT, 3))
        assertThat(ListImport.plan(list, list, Mode.MERGE).changed).isEqualTo(0)
        assertThat(ListImport.plan(list, list, Mode.REPLACE).changed).isEqualTo(0)
    }
}
