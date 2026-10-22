package app.kilya.domain

import app.kilya.api.infrastructure.Serializer
import app.kilya.api.model.CreateFallEventDto
import app.kilya.api.model.FallEventResponseDto
import app.kilya.domain.model.MinuteStartRules
import app.kilya.domain.model.MinuteStartRules.Verdict
import app.kilya.domain.model.minuteStart
import app.kilya.domain.model.toAppInstant
import app.kilya.domain.model.toIsoUtc
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeTest {

    @Test
    fun minuteStartDropsSecondsAndMillis() {
        assertEquals(
            Instant.parse("2026-10-22T09:15:00Z"),
            Instant.parse("2026-10-22T09:15:59.999999999Z").minuteStart(),
        )
    }

    @Test
    fun isoUtcAlwaysHasMillisAndZ() {
        assertEquals("2026-10-22T09:15:00.000Z", Instant.parse("2026-10-22T09:15:00Z").toIsoUtc())
        assertEquals("2026-10-22T09:15:07.120Z", Instant.parse("2026-10-22T09:15:07.120987Z").toIsoUtc())
    }

    @Test
    fun minuteStartTextAlwaysEndsWithZeroSecondsAndMillis() {
        // Rastgele anlardan üretilen her minuteStart backend kuralına uymalı
        val base = Instant.parse("2026-10-22T00:00:00Z")
        (0 until 10_000L).map { base.plusMillis(it * 7_919) }.forEach {
            assertTrue(it.minuteStart().toIsoUtc().endsWith(":00.000Z"))
        }
    }

    @Test
    fun localOffsetFromServerConvertsToSameInstant() {
        // Sunucu Z ile döner ama kural gereği başka ofset de gelse aynı an olmalı
        val istanbul = OffsetDateTime.parse("2026-10-22T12:15:00+03:00")
        assertEquals(Instant.parse("2026-10-22T09:15:00Z"), istanbul.toAppInstant())
    }

    @Test
    fun requestDatesAreSentAsIsoUtcText() {
        val dto = CreateFallEventDto(
            clientEventId = "7f1c2a7e-3b7d-4a7e-9a55-0d1f9a1d2c3b",
            deviceId = UUID.fromString("0d1f9a1d-2c3b-4a7e-9a55-7f1c2a7e3b7d"),
            occurredAt = Instant.parse("2026-10-22T09:15:07.120Z").toIsoUtc(),
            confidence = 0.8,
        )
        val json = Serializer.kotlinxSerializationJson.encodeToString(CreateFallEventDto.serializer(), dto)
        assertTrue(json, json.contains(""""occurredAt":"2026-10-22T09:15:07.120Z""""))
    }

    @Test
    fun responseDatesParseToSameInstant() {
        val json = """
            {"id":"f-1","clientEventId":"c-1","deviceId":"d-1","occurredAt":"2026-10-22T09:15:07.120Z",
             "confidence":0.8,"status":"pending","createdAt":"2026-10-22T09:15:09.000Z"}
        """
        val dto = Serializer.kotlinxSerializationJson.decodeFromString(FallEventResponseDto.serializer(), json)
        assertEquals(Instant.parse("2026-10-22T09:15:07.120Z"), dto.occurredAt.toAppInstant())
    }

    @Test
    fun minuteStartRulesMirrorBackend() {
        val now = Instant.parse("2026-10-22T12:00:30Z")
        assertEquals(Verdict.OK, MinuteStartRules.check(Instant.parse("2026-10-22T12:00:00Z"), now))
        assertEquals(Verdict.NOT_MINUTE_ALIGNED, MinuteStartRules.check(Instant.parse("2026-10-22T12:00:01Z"), now))
        // 5 dk tolerans: tam sınır kabul, ötesi değil
        assertEquals(Verdict.OK, MinuteStartRules.check(Instant.parse("2026-10-22T12:05:00Z"), now))
        assertEquals(Verdict.IN_FUTURE, MinuteStartRules.check(Instant.parse("2026-10-22T12:06:00Z"), now))
        assertEquals(Verdict.OK, MinuteStartRules.check(now.minus(Duration.ofDays(30)).minuteStart().plusSeconds(60), now))
        assertEquals(Verdict.TOO_OLD, MinuteStartRules.check(now.minus(Duration.ofDays(31)).minuteStart(), now))
    }
}
