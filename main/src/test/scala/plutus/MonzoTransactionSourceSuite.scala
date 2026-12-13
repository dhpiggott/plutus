package plutus

import java.time.Instant

class MonzoTransactionSourceSuite extends munit.FunSuite:

  val leftOff: Instant = Instant.parse("2026-11-30T00:00:00Z")
  val opened: Instant = Instant.parse("2024-01-01T00:00:00Z")

  test(
    "a book is fresh when nothing is filed for any account it's asked about"
  ):
    val current = account("acc_current", opened)
    assert(accountStarts(bookStarts(), List(current)).freshBook)
    assert(
      !accountStarts(
        bookStarts(starts = Map("acc_current" -> leftOff)),
        List(current)
      ).freshBook
    )

  test("an account starts where the book left off, else at its opening"):
    val starts = accountStarts(
      bookStarts(starts = Map("acc_filed" -> leftOff)),
      List(account("acc_filed", opened))
    )
    assertEquals(starts.forAccount(account("acc_filed", opened)), Some(leftOff))
    assertEquals(starts.forAccount(account("acc_new", opened)), Some(opened))

  test("a closed account is read only on a first run"):
    val closed = account("acc_closed", opened, closed = true)
    assertEquals(
      accountStarts(bookStarts(), List(closed)).forAccount(closed),
      Some(opened)
    )
    val starts = accountStarts(
      bookStarts(starts = Map("acc_current" -> leftOff)),
      List(account("acc_current", opened), closed)
    )
    assertEquals(starts.forAccount(closed), None)

  test(
    "a listed pot is planned only if the book links it or the book is fresh"
  ):
    val linked = pot("pot_linked", opened)
    val unlinked = pot("pot_unlinked", opened)
    val established = AccountStarts(
      bookStarts(
        starts = Map("acc_linked" -> leftOff),
        potAccounts = Map("pot_linked" -> "acc_linked")
      ),
      freshBook = false
    )
    assertEquals(established.forListedPot(linked), Some(leftOff))
    assertEquals(established.forListedPot(unlinked), None)
    assertEquals(
      established.forListedPot(pot("pot_linked", opened, deleted = true)),
      None
    )
    val fresh = AccountStarts(bookStarts(), freshBook = true)
    assertEquals(fresh.forListedPot(unlinked), Some(opened))
    assertEquals(
      fresh.forListedPot(pot("pot_deleted", opened, deleted = true)),
      Some(opened)
    )

  test("a transfer links a pot from either side"):
    val main = account("acc_main", opened)
    assertEquals(
      potLinks(
        List(
          ReadAccount.Main(main) -> List(
            transaction(
              "tx_out",
              potAccountId = Some("acc_pot_a"),
              potId = Some("pot_a")
            )
          ),
          ReadAccount.PotBacking(monzo.AccountId("acc_pot_b")) -> List(
            transaction("tx_in", potId = Some("pot_b"))
          )
        )
      ),
      Map(
        monzo.AccountId("acc_pot_a") -> monzo.PotId("pot_a"),
        monzo.AccountId("acc_pot_b") -> monzo.PotId("pot_b")
      )
    )

  test("a discovered pot is read from its start, clamped to the plan's window"):
    val main = account("acc_main", opened)
    val transferred = pot("pot_transferred", opened)
    val booked = pot("pot_booked", opened)
    val starts = AccountStarts(
      bookStarts(
        starts = Map("acc_main" -> leftOff, "acc_booked" -> leftOff),
        potAccounts = Map("pot_booked" -> "acc_booked")
      ),
      freshBook = false
    )
    val earliestWindowStart = Instant.parse("2026-11-01T00:00:00Z")
    val discovered = discoverPotAccounts(
      starts = starts,
      pots = List(transferred, booked),
      bookPots = Map(monzo.AccountId("acc_booked") -> booked),
      earliestWindowStart = earliestWindowStart,
      accounts = List(main),
      accountsAndTransactions = List(
        ReadAccount.Main(main) -> List(
          transaction(
            "tx_1",
            potAccountId = Some("acc_transferred"),
            potId = Some("pot_transferred")
          ),
          transaction(
            "tx_2",
            potAccountId = Some("acc_unlisted"),
            potId = Some("pot_unlisted")
          )
        )
      )
    )
    assertEquals(
      discovered.read,
      List(
        ReadAccount.PotBacking(monzo.AccountId("acc_booked")) ->
          ListTransactionsSince.Timestamp(leftOff),
        ReadAccount.PotBacking(monzo.AccountId("acc_transferred")) ->
          ListTransactionsSince.Timestamp(earliestWindowStart)
      )
    )
    assertEquals(discovered.unidentified, List(monzo.AccountId("acc_unlisted")))
    assertEquals(
      discovered.clamped.map(clamped => (clamped.accountId, clamped.start)),
      List(monzo.AccountId("acc_transferred") -> opened)
    )

  test("a pot is named by the window's transfer before the book's link"):
    val renamed = pot("pot_renamed", opened)
    val stale = pot("pot_stale", opened)
    val potAccount = monzo.AccountId("acc_pot")
    assertEquals(
      potsByAccountId(
        byAccount = List(
          ReadAccount.PotBacking(potAccount) -> List(
            transaction("tx_in", potId = Some("pot_renamed"))
          )
        ),
        pots = List(renamed, stale),
        bookPots = Map(
          potAccount -> stale,
          monzo.AccountId("acc_unread") -> stale
        )
      ),
      Map(potAccount -> renamed)
    )

def bookStarts(
    starts: Map[String, Instant] = Map.empty,
    potAccounts: Map[String, String] = Map.empty
): BookStarts =
  BookStarts(
    start = accountId => starts.get(accountId.value),
    potAccount = potId => potAccounts.get(potId.value).map(monzo.AccountId(_))
  )
