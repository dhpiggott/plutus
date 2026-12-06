package porcupine

import cats.effect.*
import munit.CatsEffectSuite
import porcupine.Codec.*
import scodec.bits.ByteVector

// The two Sqlite.scala files have no shared trait to hold them in step, so
// this is what does: the same round trips through each row's bindings, which
// differ in everything below the Connection and Statement they expose.
class SqliteSuite extends CatsEffectSuite:

  test("every value type survives a round trip"):
    val row = (
      Long.MinValue,
      0.1,
      "£ é 日本 💰",
      ByteVector(0, 1, 2, 255),
      Option.empty[Long]
    )
    withValuesTable: db =>
      for
        _ <- insertValues(db, row)
        read <- selectValues(db)
      yield assertEquals(read, List(row))

  test("empty text and an empty blob aren't null"):
    val row = (0L, 0.0, "", ByteVector.empty, Option(42L))
    withValuesTable: db =>
      for
        _ <- insertValues(db, row)
        read <- selectValues(db)
      yield assertEquals(read, List(row))

  test("a statement rebinds cleanly for every row it inserts"):
    val rows = (1 to 100).toList.map: n =>
      (
        n.toLong,
        n / 10.0,
        s"row $n",
        ByteVector.fill(n.toLong)(n.toByte),
        Option.when(n % 2 == 0)(n.toLong)
      )
    withValuesTable: db =>
      for
        _ <- fs2.Stream
          .emits(rows)
          .through(db.pipe(insertValuesCommand, chunkSize = 1))
          .compile
          .drain
        read <- selectValues(db)
      yield assertEquals(read, rows)

  test("a statement that fails says why"):
    withValuesTable: db =>
      db.execute(sql"insert into missing values (1)".command)
        .attempt
        .map: result =>
          assert(
            result.left.exists(_.getMessage.contains("no such table")),
            result
          )

def withValuesTable[A](use: Database[IO] => IO[A]): IO[A] =
  Database
    .open[IO](":memory:")
    .use: db =>
      db.execute(
        sql"""
          create table vals (
            id integer primary key,
            i integer not null,
            r real not null,
            t text not null,
            b blob not null,
            n integer
          )
        """.command
      ) *> use(db)

type Values = (Long, Double, String, ByteVector, Option[Long])

def insertValues(db: Database[IO], row: Values): IO[Unit] =
  db.execute(insertValuesCommand, row)

lazy val insertValuesCommand: Query[Values, Unit] =
  sql"""
    insert into vals (i, r, t, b, n)
    values ($integer, $real, $text, $blob, ${integer.opt})
  """.command

def selectValues(db: Database[IO]): IO[List[Values]] =
  db.execute(
    sql"select i, r, t, b, n from vals order by id".query(
      integer *: real *: text *: blob *: integer.opt *: nil
    )
  )
