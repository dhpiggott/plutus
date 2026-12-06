package plutus

import java.time.Instant
import java.time.ZoneOffset

// Run on both rows because they take the calendar date differently (see
// Host): java.time on the JVM, libc on Native, where java.time always answers
// in UTC. The zones are real ones rather than fixed offsets so that each row
// reads them the way it would on a user's machine.
class NeutralPostDateSuite extends munit.FunSuite:

  test("an instant takes the calendar date of the machine's zone"):
    val lateEvening = Instant.parse("2026-07-01T23:30:00Z")
    assertEquals(
      inMachineZone("Europe/London")(neutralPostDate(lateEvening)),
      Instant.parse("2026-07-02T10:59:00Z")
    )
    assertEquals(
      inMachineZone("UTC")(neutralPostDate(lateEvening)),
      Instant.parse("2026-07-01T10:59:00Z")
    )

  test("the zone's rules for the instant's own date apply"):
    val lateEvening = Instant.parse("2026-12-01T23:30:00Z")
    assertEquals(
      inMachineZone("Europe/London")(neutralPostDate(lateEvening)),
      Instant.parse("2026-12-01T10:59:00Z")
    )

  test("zones either side of UTC move a date both ways"):
    val midday = Instant.parse("2026-12-05T12:00:00Z")
    assertEquals(
      inMachineZone("Pacific/Auckland")(neutralPostDate(midday)),
      Instant.parse("2026-12-06T10:59:00Z")
    )
    val earlyMorning = Instant.parse("2026-12-05T05:00:00Z")
    assertEquals(
      inMachineZone("America/Los_Angeles")(neutralPostDate(earlyMorning)),
      Instant.parse("2026-12-04T10:59:00Z")
    )

  test("a neutral post date reads as the same date from UTC-11 to UTC+12"):
    val postDate =
      inMachineZone("UTC")(
        neutralPostDate(Instant.parse("2026-03-14T00:00:00Z"))
      )
    (-11 to 12).foreach: hours =>
      assertEquals(
        postDate.atOffset(ZoneOffset.ofHours(hours)).toLocalDate.toString,
        "2026-03-14",
        s"at UTC${if hours < 0 then "" else "+"}$hours"
      )

  test("GnuCash's timestamp is UTC to the second"):
    assertEquals(
      formatTimestamp(Instant.parse("2026-07-02T10:59:00.123Z")),
      "2026-07-02 10:59:00"
    )
