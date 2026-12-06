package plutus

class GnuCashBookSuite extends munit.FunSuite:

  test("an asset account's name ends with its Monzo account ID"):
    assertEquals(
      assetAccountPath(
        List("Assets", "Current Assets", "Monzo", "Current"),
        monzo.AccountId("acc_00009abcDEFghi")
      ),
      List("Assets", "Current Assets", "Monzo", "Current (00009ABCDEFGHI)")
    )

  test("a retired account's canonical path is under the Archive subroot"):
    assertEquals(
      canonicalPathString(List("Assets", "Monzo"), retired = false),
      "Root Account/Assets/Monzo"
    )
    assertEquals(
      canonicalPathString(List("Assets", "Monzo"), retired = true),
      "Root Account/Archive/Assets/Monzo"
    )
