package plutus

import scala.scalanative.libc
import scala.scalanative.posix
import scala.scalanative.unsafe.*

// Runs body as if the machine were in zone, by changing what this row's
// Host.localDate reads: libc's zone, which comes from TZ, re-read by the
// tzset() Host.localDate calls each time. The test binary runs one suite at a
// time, so nothing else reads it meanwhile.
def inMachineZone[A](zone: String)(body: => A): A =
  val previous = libc.stdlib.getenv(c"TZ") match
    case null  => None
    case value => Some(fromCString(value))
  setTz(Some(zone))
  try body
  finally setTz(previous)

def setTz(zone: Option[String]): Unit =
  val result = zone match
    case Some(value) =>
      Zone:
        posix.stdlib.setenv(c"TZ", toCString(value), 1)

    case None =>
      posix.stdlib.unsetenv(c"TZ")
  if result != 0 then throw IllegalStateException(s"Couldn't set TZ to $zone")
