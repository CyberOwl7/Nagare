package io.github.cyberowl7.nagare.core.model

import com.google.common.truth.Truth.assertThat
import io.github.cyberowl7.nagare.core.model.NetworkSpeeds.DEFAULT_SEED_FACTOR
import io.github.cyberowl7.nagare.core.model.SpeedSample.Source.STREAM
import io.github.cyberowl7.nagare.core.model.SpeedSample.Source.TEST
import io.github.cyberowl7.nagare.core.model.StreamOutlook.Verdict
import org.junit.Test

class NetworkSpeedTest {
    private val now = 1_000_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun profile(vararg samples: SpeedSample, metered: Boolean = false) =
        NetworkProfile("wifi:abc", NetworkKind.WIFI, "Home", metered = metered, samples = samples.toList())

    private fun test(down: Long, up: Long, ageDays: Int = 0) = SpeedSample(now - ageDays * day, TEST, down, up)
    private fun stream(down: Long, seeders: Int?, up: Long = 0, capped: Boolean = false, leechers: Int? = null) =
        SpeedSample(now, STREAM, down, up, seeders, leechers, capped)

    @Test
    fun `capacity comes from recent speed tests, else the best stream, else Android's estimate`() {
        val tested = profile(test(10_000_000, 1_000_000), test(30_000_000, 3_000_000), test(20_000_000, 2_000_000), test(90_000_000, 9_000_000, ageDays = 90))
        assertThat(NetworkSpeeds.capacity(tested, now)).isEqualTo(Capacity(20_000_000, 2_000_000, Capacity.Basis.TEST))

        // A stream faster than the tests: the line is at least that fast.
        val beaten = NetworkSpeeds.record(tested, stream(25_000_000, seeders = 300))
        assertThat(NetworkSpeeds.capacity(beaten, now).downBytesPerSec).isEqualTo(25_000_000)

        val streamed = profile(stream(4_000_000, 50, up = 500_000), stream(6_000_000, 80))
        assertThat(NetworkSpeeds.capacity(streamed, now)).isEqualTo(Capacity(6_000_000, 500_000, Capacity.Basis.STREAMS))

        assertThat(NetworkSpeeds.capacity(profile(), now, systemDownBytesPerSec = 5_000_000))
            .isEqualTo(Capacity(5_000_000, null, Capacity.Basis.SYSTEM))
        assertThat(NetworkSpeeds.capacity(profile(), now).basis).isEqualTo(Capacity.Basis.NONE)
    }

    @Test
    fun `only the newest samples are kept`() {
        var p = profile()
        repeat(NetworkSpeeds.MAX_SAMPLES + 5) { p = NetworkSpeeds.record(p, stream(it.toLong() + 1, 10)) }
        assertThat(p.samples).hasSize(NetworkSpeeds.MAX_SAMPLES)
        assertThat(p.samples.last().downBytesPerSec).isEqualTo(NetworkSpeeds.MAX_SAMPLES + 5L)
    }

    @Test
    fun `the swarm factor is learned from streams the line didn't hold back`() {
        assertThat(NetworkSpeeds.seedFactor(profile(), capacityDown = null)).isEqualTo(DEFAULT_SEED_FACTOR)
        // 100 seeders at 20 MB/s: k = 20e6 / 100^0.7 ≈ 796 KB/s, three times the default.
        val fast = (1..3).map { stream(20_000_000, seeders = 100) }.toTypedArray()
        val learned = NetworkSpeeds.seedFactor(profile(*fast), capacityDown = 100_000_000)
        assertThat(learned).isIn(780_000L..810_000L)
        // One stream only moves it a third of the way from the default.
        val one = NetworkSpeeds.seedFactor(profile(stream(20_000_000, seeders = 100)), capacityDown = 100_000_000)
        assertThat(one).isIn(DEFAULT_SEED_FACTOR..learned)
        // Streams held back by the network's limit or line say nothing about the swarm.
        val held = profile(stream(20_000_000, 100, capped = true), stream(9_500_000, 100))
        assertThat(NetworkSpeeds.seedFactor(held, capacityDown = 10_000_000)).isEqualTo(DEFAULT_SEED_FACTOR)
    }

    @Test
    fun `a stream's outlook weighs the swarm against the line and what playback needs`() {
        val gigabit = Capacity(110_000_000, 110_000_000, Capacity.Basis.TEST)
        val slowLine = Capacity(1_000_000, 200_000, Capacity.Basis.TEST)
        val size = 1_400_000_000L // a 24-minute 1080p episode: about 0.97 MB/s
        val duration = 24 * 60
        fun outlook(seeders: Int?, capacity: Capacity, limit: Int? = null, leechers: Int? = null) =
            NetworkSpeeds.outlook(seeders, leechers, size, duration, Quality.P1080, capacity, DEFAULT_SEED_FACTOR, limit)

        assertThat(outlook(0, gigabit).verdict).isEqualTo(Verdict.DEAD)
        assertThat(outlook(200, gigabit).verdict).isEqualTo(Verdict.SMOOTH)
        assertThat(outlook(200, gigabit).neededBytesPerSec).isEqualTo(size / duration)
        assertThat(outlook(3, gigabit).verdict).isEqualTo(Verdict.TOO_SLOW) // about 0.66 MB/s from the swarm
        assertThat(outlook(5, gigabit).verdict).isEqualTo(Verdict.MAY_BUFFER) // about 0.95 MB/s
        assertThat(outlook(5, gigabit, leechers = 12).verdict).isEqualTo(Verdict.GOOD) // leechers help
        assertThat(outlook(200, slowLine).verdict).isEqualTo(Verdict.MAY_BUFFER) // the line holds it back
        assertThat(outlook(200, gigabit, limit = 512).verdict).isEqualTo(Verdict.TOO_SLOW) // so does a low limit
        // Without a seeder count only a line too slow for it is certain.
        assertThat(outlook(null, gigabit).verdict).isEqualTo(Verdict.UNKNOWN)
        assertThat(outlook(null, Capacity(300_000, null, Capacity.Basis.TEST)).verdict).isEqualTo(Verdict.TOO_SLOW)
        assertThat(outlook(null, gigabit, limit = 5000).verdict).isEqualTo(Verdict.UNKNOWN)
        assertThat(outlook(null, gigabit, limit = 5000).expectedBytesPerSec).isNull()
        assertThat(outlook(null, gigabit, limit = 512).verdict).isEqualTo(Verdict.TOO_SLOW)
        assertThat(outlook(200, Capacity(null, null, Capacity.Basis.NONE)).verdict).isEqualTo(Verdict.SMOOTH)
    }

    @Test
    fun `fewest seeders for a smooth stream, unless the network itself is too slow`() {
        val fast = Capacity(110_000_000, null, Capacity.Basis.TEST)
        // 1080p needs 0.75 MB/s; smooth is twice that: (1.5e6 / 307200)^(1/0.7) ≈ 9.6.
        assertThat(NetworkSpeeds.seedersForSmooth(Quality.P1080, fast, DEFAULT_SEED_FACTOR)).isEqualTo(10)
        assertThat(NetworkSpeeds.seedersForSmooth(Quality.P2160, fast, DEFAULT_SEED_FACTOR)).isEqualTo(70)
        assertThat(NetworkSpeeds.seedersForSmooth(Quality.P1080, Capacity(1_000_000, null, Capacity.Basis.TEST), DEFAULT_SEED_FACTOR)).isNull()
        assertThat(NetworkSpeeds.seedersForSmooth(Quality.P1080, fast, DEFAULT_SEED_FACTOR, downloadLimitKiBps = 1024)).isNull()
    }

    @Test
    fun `limits suggested for mobile data, an asymmetric line, a fast line and an unmeasured one`() {
        val mobile = NetworkSpeeds.suggestLimits(profile(metered = true), Capacity(5_000_000, 1_000_000, Capacity.Basis.TEST), Quality.P1080)
        assertThat(mobile.uploadKiBps).isEqualTo(64)
        assertThat(mobile.downloadKiBps).isEqualTo(1536) // twice 1080p's 0.75 MB/s, in 256 KiB steps

        val cable = NetworkSpeeds.suggestLimits(profile(), Capacity(12_500_000, 1_250_000, Capacity.Basis.TEST), Quality.P1080)
        assertThat(cable.uploadKiBps).isEqualTo(976) // 80% of 1.25 MB/s
        assertThat(cable.downloadKiBps).isEqualTo(10496) // 85% of 12.5 MB/s
        assertThat(cable.reasons.joinToString()).contains("80%")

        val fibre = NetworkSpeeds.suggestLimits(profile(), Capacity(110_000_000, 110_000_000, Capacity.Basis.TEST), Quality.P1080)
        assertThat(fibre.downloadKiBps to fibre.uploadKiBps).isEqualTo(0 to 0)

        val unknown = NetworkSpeeds.suggestLimits(profile(), Capacity(8_000_000, null, Capacity.Basis.SYSTEM), Quality.P1080)
        assertThat(unknown.downloadKiBps to unknown.uploadKiBps).isEqualTo(0 to 0)
        assertThat(unknown.reasons).containsExactly("Test the speed for a suggestion")
    }
}

class NetworkBookTest {
    @Test
    fun `a network seen again keeps the name the user gave it, and the list keeps the most recent ones`() {
        var list = NetworkProfiles.seen(emptyList(), "wifi:1", NetworkKind.WIFI, "Wi-Fi · fritz.box", metered = false, nowMs = 1)
        list = NetworkProfiles.update(list, "wifi:1") { it.copy(name = "Home", named = true) }
        list = NetworkProfiles.seen(list, "wifi:1", NetworkKind.WIFI, "Wi-Fi · fritz.box", metered = true, nowMs = 2)
        assertThat(list.single().name).isEqualTo("Home")
        assertThat(list.single().metered).isTrue()
        repeat(NetworkProfiles.MAX_NETWORKS) { list = NetworkProfiles.seen(list, "wifi:x$it", NetworkKind.WIFI, "Wi-Fi", false, nowMs = 10L + it) }
        assertThat(list).hasSize(NetworkProfiles.MAX_NETWORKS)
        assertThat(list.map { it.id }).doesNotContain("wifi:1") // the least recently seen goes
    }

    @Test
    fun `local network ids depend on what the router hands out, not on the order of DNS servers`() {
        val home = NetworkIds.local(NetworkKind.WIFI, "192.168.1.1", "192.168.1.0/24", listOf("192.168.1.1", "1.1.1.1"), "fritz.box")
        assertThat(home).startsWith("wifi:")
        assertThat(NetworkIds.local(NetworkKind.WIFI, "192.168.1.1", "192.168.1.0/24", listOf("1.1.1.1", "192.168.1.1"), "FRITZ.BOX")).isEqualTo(home)
        assertThat(NetworkIds.local(NetworkKind.WIFI, "192.168.0.1", "192.168.0.0/24", listOf("192.168.0.1"), null)).isNotEqualTo(home)
        assertThat(NetworkIds.mobile("26202")).isEqualTo("mobile:26202")
        assertThat(NetworkIds.mobile("")).isEqualTo("mobile:unknown")
        assertThat(NetworkIds.defaultName(NetworkKind.MOBILE, "Vodafone")).isEqualTo("Mobile data · Vodafone")
        assertThat(NetworkIds.defaultName(NetworkKind.WIFI, null)).isEqualTo("Wi-Fi")
    }

    @Test
    fun `the sustained rate is the best ten-second average`() {
        val rate = SustainedRate(windowSeconds = 3)
        listOf(0L, 10, 20, 30, 0, 0).forEach(rate::add)
        assertThat(rate.best).isEqualTo(20) // (10 + 20 + 30) / 3
        assertThat(rate.count).isEqualTo(6)
        assertThat(SustainedRate().apply { add(5_000_000) }.best).isEqualTo(0) // too short to tell
    }
}
