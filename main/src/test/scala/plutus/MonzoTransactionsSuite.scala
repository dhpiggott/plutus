package plutus

class MonzoTransactionsSuite extends munit.FunSuite:

  test("£0 card checks and declined authorisations aren't material"):
    val spend = transaction("tx_spend")
    assertEquals(
      materialTransactions(
        List(
          transaction("tx_check", amount = BigInt(0)),
          spend,
          transaction("tx_declined", declineReason = Some("INSUFFICIENT_FUNDS"))
        )
      ),
      List(spend)
    )

  test(
    "the payee is the merchant, then the counterparty, then the description"
  ):
    assertEquals(
      payee(
        transaction(
          "tx_1",
          description = "CAFE*1234",
          merchant = Some("Cafe"),
          counterparty = Some("Someone")
        )
      ),
      "Cafe"
    )
    assertEquals(
      payee(
        transaction(
          "tx_2",
          description = "Transfer",
          counterparty = Some("Someone")
        )
      ),
      "Someone"
    )
    assertEquals(
      payee(transaction("tx_3", description = "Interest")),
      "Interest"
    )

  test("minor units become pounds exactly"):
    assertEquals(majorUnits(BigInt(-360)), BigDecimal("-3.60"))
    assertEquals(majorUnits(BigInt(5)), BigDecimal("0.05"))
