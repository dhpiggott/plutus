package porcupine

import libsqlite.all.*

import scala.scalanative.libc.string.memcpy
import scala.scalanative.unsafe.*
import scala.scalanative.unsigned.*

object Sqlite:

  final class Statement private[Sqlite] (
      db: Ptr[sqlite3],
      stmt: Ptr[sqlite3_stmt]
  ) extends AutoCloseable:
    // sqlite3_bind_text/blob receive raw pointers into these arrays with the
    // SQLITE_STATIC destructor (passed as `null` below). The arrays must
    // outlive the statement's last `step()`; `reset()` clears them.
    private var bindRefs: List[Array[Byte]] = Nil

    def bindBlob(i: Int, value: Array[Byte]): Unit =
      bindRefs = value :: bindRefs
      guard(db):
        sqlite3_bind_blob64(
          stmt,
          i,
          pointerTo(value),
          sqlite_uint64(value.length.toULong),
          null
        )

    def bindDouble(i: Int, value: Double): Unit =
      guard(db)(sqlite3_bind_double(stmt, i, value))

    def bindLong(i: Int, value: Long): Unit =
      guard(db)(sqlite3_bind_int64(stmt, i, sqlite_int64(value)))

    def bindNull(i: Int): Unit = guard(db)(sqlite3_bind_null(stmt, i))

    def bindText(i: Int, value: String): Unit =
      val b = value.getBytes
      bindRefs = b :: bindRefs
      guard(db):
        sqlite3_bind_text(stmt, i, pointerTo(b), b.length, null)

    // Array.at checks its index, so an empty array has no element to point
    // at: binding "" or an empty blob threw ArrayIndexOutOfBoundsException
    // (SqliteSuite). A NULL pointer won't do either, since sqlite binds NULL
    // for it rather than an empty value. At length 0 sqlite reads nothing, so
    // any other pointer does.
    private def pointerTo(bytes: Array[Byte]): Ptr[Byte] =
      if bytes.isEmpty then c"" else bytes.at(0)

    def close(): Unit = guard(db)(sqlite3_finalize(stmt))

    def column(i: Int): Long | Double | String | Array[Byte] | Null =
      sqlite3_column_type(stmt, i) match
        case SQLITE_NULL    => null
        case SQLITE_INTEGER => sqlite3_column_int64(stmt, i).value
        case SQLITE_FLOAT   => sqlite3_column_double(stmt, i)
        case SQLITE_TEXT    =>
          fromCString:
            sqlite3_column_text(stmt, i).asInstanceOf[CString]
        case SQLITE_BLOB =>
          val len = sqlite3_column_bytes(stmt, i)
          val arr = new Array[Byte](len)
          if len > 0 then
            memcpy(arr.at(0), sqlite3_column_blob(stmt, i), len.toCSize): Unit
          arr
        case other =>
          throw IllegalStateException(s"Unknown SQLite column type $other")

    def columnCount: Int = sqlite3_column_count(stmt)

    def reset(): Unit =
      bindRefs = Nil
      guard(db)(sqlite3_reset(stmt))

    def step(): Boolean =
      sqlite3_step(stmt) match
        case SQLITE_ROW  => true
        case SQLITE_DONE => false
        case other       =>
          guard(db)(other)
          false

  final class Connection private[Sqlite] (db: Ptr[sqlite3])
      extends AutoCloseable:
    def close(): Unit = guard(sqlite3_close(db))

    def prepare(sql: String): Statement =
      val sqlBytes = sql.getBytes
      val stmtPtr = stackalloc[Ptr[sqlite3_stmt]]()
      guard(db):
        sqlite3_prepare_v2(db, sqlBytes.at(0), sqlBytes.length, stmtPtr, null)
      Statement(db, !stmtPtr)

  def open(filename: String): Connection =
    val fn = (filename + 0.toChar).getBytes
    val dbPtr = stackalloc[Ptr[sqlite3]]()
    val flags = SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_NOMUTEX
    try guard(sqlite3_open_v2(fn.at(0), dbPtr, flags, null))
    catch
      case t: RuntimeException =>
        if !dbPtr ne null then sqlite3_close(!dbPtr): Unit
        throw t
    Connection(!dbPtr)

  inline private def guard(rc: CInt): Unit =
    if rc != SQLITE_OK then
      throw RuntimeException(fromCString(sqlite3_errstr(rc)))

  inline private def guard(db: Ptr[sqlite3])(rc: CInt): Unit =
    if rc != SQLITE_OK then
      throw RuntimeException(fromCString(sqlite3_errmsg(db)))
