package plutus

import cats.effect.*
import munit.CatsEffectSuite
import porcupine.*
import porcupine.Codec.*

// What makes --dry-run safe: a dry run's writes never survive it, and
// rowsChanged still notices that it tried.
class TransactSuite extends CatsEffectSuite:

  test("withoutCommitting rolls back its body's writes but still counts them"):
    withScratchTable: db =>
      for
        _ <- db.withoutCommitting(insertScratchRow(db))
        rows <- scratchRows(db)
        changed <- db.rowsChanged
      yield
        assertEquals(rows, 0L)
        assertEquals(changed, 1L)

  test("transact commits its body's writes"):
    withScratchTable: db =>
      for
        _ <- db.transact(insertScratchRow(db))
        rows <- scratchRows(db)
        changed <- db.rowsChanged
      yield
        assertEquals(rows, 1L)
        assertEquals(changed, 1L)

  test("transact rolls back a body that fails, and fails with it"):
    withScratchTable: db =>
      for
        result <- db
          .transact(
            insertScratchRow(db) *> IO.raiseError(RuntimeException("boom"))
          )
          .attempt
        rows <- scratchRows(db)
      yield
        assertEquals(result.left.toOption.map(_.getMessage), Some("boom"))
        assertEquals(rows, 0L)

  test("transactOrRollBack rolls back a dry run"):
    withScratchTable: db =>
      for
        _ <- db.transactOrRollBack(dryRun = true)(insertScratchRow(db))
        _ <- db.transactOrRollBack(dryRun = false)(insertScratchRow(db))
        rows <- scratchRows(db)
      yield assertEquals(rows, 1L)

def withScratchTable[A](use: Database[IO] => IO[A]): IO[A] =
  Database
    .open[IO](":memory:")
    .use: db =>
      db.execute(sql"create table scratch (n integer not null)".command) *>
        use(db)

def insertScratchRow(db: Database[IO]): IO[Unit] =
  db.execute(sql"insert into scratch (n) values (1)".command)

def scratchRows(db: Database[IO]): IO[Long] =
  db.unique(sql"select count(*) from scratch".query(integer))
