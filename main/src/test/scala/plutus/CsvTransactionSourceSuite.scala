package plutus

import cats.effect.*
import munit.CatsEffectSuite

import java.time.Instant

class CsvTransactionSourceSuite extends CatsEffectSuite:

  given verbosity: Verbosity = Verbosity.ERROR

  test("an amount is read back into minor units"):
    assertEquals(csvMinorUnits("12.34"), Right(BigInt(1234)))
    assertEquals(csvMinorUnits("-3.6"), Right(BigInt(-360)))
    assertEquals(csvMinorUnits("7"), Right(BigInt(700)))
    assert(csvMinorUnits("1.234").isLeft)
    assert(csvMinorUnits("twelve").isLeft)

  test("a date and time are read as UTC"):
    assertEquals(
      csvCreated("01/07/2026", "00:30:00").map(_.asInstant),
      Right(Instant.parse("2026-07-01T00:30:00Z"))
    )
    assert(csvCreated("2026-07-01", "00:30:00").isLeft)
    assert(csvCreated("01/07/2026", "00:30").isLeft)

  test("a statement is decoded by header name"):
    withStatement(
      "Notes and #tags,Transaction ID,Date,Time,Name,Category,Amount,Currency,Description,Emoji",
      ",tx_1,01/07/2026,00:30:00,,savings,100.00,GBP,Transfer from Current,",
      "a note,tx_2,02/07/2026,09:00:00,Monzo,income,0.12,GBP,Interest,💰"
    ): statement =>
      csvStatement(statement).map: decoded =>
        assertEquals(decoded.currency, Some(monzo.Currency("GBP")))
        val transactions = decoded.transactions.map: transaction =>
          (
            transaction.id.value,
            transaction.created.value.asInstant,
            transaction.amount.value,
            payee(transaction),
            transaction.category.map(_.value),
            transaction.notes.value
          )
        assertEquals(
          transactions,
          List(
            (
              "tx_1",
              Instant.parse("2026-07-01T00:30:00Z"),
              BigInt(10000),
              "Transfer from Current",
              Some("savings"),
              ""
            ),
            (
              "tx_2",
              Instant.parse("2026-07-02T09:00:00Z"),
              BigInt(12),
              "Monzo",
              Some("income"),
              "a note"
            )
          )
        )

  test("a statement in more than one currency is refused"):
    withStatement(
      "Transaction ID,Date,Time,Amount,Currency,Description",
      "tx_1,01/07/2026,00:30:00,1.00,GBP,",
      "tx_2,01/07/2026,00:31:00,1.00,EUR,"
    ): statement =>
      assertIO(
        csvStatement(statement).attempt.map(errorMessage),
        Some(
          s"$statement holds more than one currency (EUR, GBP), so it isn't one account's statement."
        )
      )

  test("a missing column names the columns the file does have"):
    withStatement(
      "Transaction ID,Date,Time,Amount,Description",
      "tx_1,01/07/2026,00:30:00,1.00,"
    ): statement =>
      val expected =
        "no Currency column; this file's columns are Transaction ID, Date, Time, Amount, Description"
      csvStatement(statement).attempt.map: result =>
        assert(errorMessage(result).exists(_.endsWith(expected)), result)

def withStatement[A](lines: String*)(
    use: fs2.io.file.Path => IO[A]
): IO[A] =
  fs2.io.file
    .Files[IO]
    .tempFile
    .use: statement =>
      fs2.Stream
        .emits(lines.map(_ + "\n"))
        .through(fs2.io.file.Files[IO].writeUtf8(statement))
        .compile
        .drain *> use(statement)

def errorMessage[A](result: Either[Throwable, A]): Option[String] =
  result.left.toOption.map(_.getMessage)
