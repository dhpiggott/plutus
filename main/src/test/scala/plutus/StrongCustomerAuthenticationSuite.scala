package plutus

import java.time.Duration
import java.time.Instant

class StrongCustomerAuthenticationSuite extends munit.FunSuite:

  val now: Instant = Instant.parse("2026-12-06T12:00:00Z")

  test("a window within the last 90 days needs no fresh authorisation"):
    assert(
      !requiresStrongCustomerAuthentication(
        earliestWindowStart = now.minus(Duration.ofDays(89)),
        state = stateAuthorizedAt(now.minus(Duration.ofDays(30))),
        now = now
      )
    )

  test("a window reaching back past 90 days needs one"):
    assert(
      requiresStrongCustomerAuthentication(
        earliestWindowStart = now.minus(Duration.ofDays(91)),
        state = stateAuthorizedAt(now.minus(Duration.ofDays(30))),
        now = now
      )
    )

  test("an authorisation from the last five minutes already covers it"):
    assert(
      !requiresStrongCustomerAuthentication(
        earliestWindowStart = now.minus(Duration.ofDays(365)),
        state = stateAuthorizedAt(now.minus(Duration.ofMinutes(4))),
        now = now
      )
    )

def stateAuthorizedAt(instant: Instant): State =
  State(
    clientId = monzo.ClientId("client"),
    clientSecret = monzo.ClientSecret("secret"),
    authorizedAt = AuthorizedAt(instant.asSmithyTimestamp),
    refreshToken = monzo.RefreshToken("refresh")
  )
