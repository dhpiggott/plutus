package plutus

class GnuCashTransactionSinkSuite extends munit.FunSuite:

  test("a category files under its own expense account unless it's a transfer"):
    assertEquals(
      categoryTarget(transaction("tx_1", category = Some("eating_out"))),
      List("Expenses", "Eating Out")
    )
    assertEquals(
      categoryTarget(transaction("tx_2")),
      List("Expenses", "General")
    )
    assertEquals(
      categoryTarget(transaction("tx_3", category = Some("income"))),
      List("Income", "General")
    )
    assertEquals(
      categoryTarget(transaction("tx_4", category = Some("savings"))),
      List("Assets", "Transfers")
    )
    assertEquals(
      categoryTarget(transaction("tx_5", category = Some("transfers"))),
      List("Assets", "Transfers")
    )

  test("an amount reads in the book currency's own fraction and symbol"):
    val gbp = Commodity(guid = "gbp", mnemonic = "GBP", fraction = 100)
    assertEquals(formatAmount(1234, gbp), "£12.34")
    assertEquals(formatAmount(-360, gbp), "-£3.60")
    assertEquals(formatAmount(5, gbp), "£0.05")
    assertEquals(
      formatAmount(
        1234,
        Commodity(guid = "usd", mnemonic = "USD", fraction = 100)
      ),
      "USD12.34"
    )
