package plutus

import java.time.Instant

// Builders for the Monzo shapes the suites hand to the code under test. Each
// fills what that code doesn't read with a placeholder, so a test names only
// what it is about.

def account(
    id: String,
    created: Instant,
    closed: Boolean = false
): monzo.Account =
  monzo.Account(
    id = monzo.AccountId(id),
    accountType = monzo.AccountType("uk_retail"),
    closed = monzo.Closed(closed),
    created = monzo.Created(created.asSmithyTimestamp),
    description = monzo.Description(id)
  )

def pot(
    id: String,
    created: Instant,
    deleted: Boolean = false
): monzo.Pot =
  monzo.Pot(
    id = monzo.PotId(id),
    name = monzo.Name(id),
    currency = monzo.Currency(gbpCurrencyCode),
    created = monzo.Created(created.asSmithyTimestamp),
    deleted = monzo.Deleted(deleted)
  )

def transaction(
    id: String,
    amount: BigInt = BigInt(-100),
    description: String = "",
    category: Option[String] = None,
    merchant: Option[String] = None,
    counterparty: Option[String] = None,
    declineReason: Option[String] = None,
    potAccountId: Option[String] = None,
    potId: Option[String] = None
): monzo.Transaction =
  monzo.Transaction(
    id = monzo.TransactionId(id),
    created = monzo.Created(
      Instant.parse("2026-12-01T12:00:00Z").asSmithyTimestamp
    ),
    amount = monzo.Amount(amount),
    declineReason = declineReason.map(monzo.DeclineReason(_)),
    category = category.map(monzo.Category(_)),
    merchant = merchant.map(name => monzo.Merchant(monzo.Name(name))),
    counterparty = monzo.Counterparty(name = counterparty.map(monzo.Name(_))),
    description = monzo.Description(description),
    notes = monzo.Notes(""),
    metadata = Option.when(potAccountId.isDefined || potId.isDefined):
      monzo.Metadata(
        potAccountId = potAccountId.map(monzo.AccountId(_)),
        potId = potId.map(monzo.PotId(_))
      )
  )
