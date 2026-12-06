package plutus

import java.time.ZoneId
import java.util.TimeZone

// Runs body as if the machine were in zone, by changing what this row's
// Host.localDate reads: java.time's default zone, which TimeZone.setDefault
// replaces for the whole JVM. The test JVM is forked and runs one suite at a
// time, so nothing else reads it meanwhile. ZoneId.of rather than
// TimeZone.getTimeZone, which answers GMT for a zone it doesn't know.
def inMachineZone[A](zone: String)(body: => A): A =
  val previous = TimeZone.getDefault
  TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(zone)))
  try body
  finally TimeZone.setDefault(previous)
