package dev.kinbridge.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import dev.kinbridge.network.removeRetracted
import java.lang.reflect.Proxy
import java.sql.DriverManager
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.ClassNode

class RoomMigrationTest {
    private val connection = DriverManager.getConnection("jdbc:sqlite::memory:")
    private val sql = connection.createStatement()
    @After fun close() = connection.close()

    private fun rows(query: String) = sql.executeQuery(query).use { result ->
        buildList {
            while (result.next()) add((1..result.metaData.columnCount).map { result.getString(it) })
        }
    }

    private fun migrate() {
        // Tables touched by the migrations, in the original v1 layout.
        sql.execute("""CREATE TABLE cached_snapshots(domain TEXT NOT NULL PRIMARY KEY, jsonPayload TEXT NOT NULL,
            fetchedAtMs INTEGER NOT NULL, etag TEXT, rev INTEGER NOT NULL, source TEXT NOT NULL)""")
        sql.execute("""CREATE TABLE chat_messages(localId TEXT NOT NULL PRIMARY KEY, sessionSeq INTEGER,
            clientRequestId TEXT, role TEXT NOT NULL, text TEXT NOT NULL, status TEXT NOT NULL,
            createdAtMs INTEGER NOT NULL, updatedAtMs INTEGER NOT NULL)""")
        for (column in listOf("sessionSeq", "clientRequestId", "createdAtMs"))
            sql.execute("CREATE INDEX index_chat_messages_$column ON chat_messages($column)")
        sql.execute("""CREATE TABLE outbox_queue(clientRequestId TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL,
            endpoint TEXT NOT NULL, payloadJson TEXT NOT NULL, expectedGeneration INTEGER, expectedSeatRev INTEGER,
            attemptCount INTEGER NOT NULL, lastError TEXT, status TEXT NOT NULL, createdAtMs INTEGER NOT NULL,
            nextRetryAtMs INTEGER NOT NULL)""")
        sql.execute("INSERT INTO cached_snapshots VALUES('home','{}',1,'old',123,'LIVE')")
        sql.execute("INSERT INTO chat_messages VALUES('local',42,'r','user','草稿','PENDING',1,2)")
        sql.execute("INSERT INTO outbox_queue VALUES('r','CHAT_SEND','app/chat/send','{}',2,3,1,'offline','SENDING',10,50)")
        val db = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java)) { _, method, args ->
            check(method.name == "execSQL" && args.size == 1)
            sql.execute(args.single() as String)
            null
        } as SupportSQLiteDatabase
        with(KinLocalDatabase) {
            assertEquals(listOf(1 to 2, 2 to 3, 3 to 4),
                listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).map { it.startVersion to it.endVersion })
            MIGRATION_1_2.migrate(db)
            assertEquals("123", rows("SELECT rev FROM cached_snapshots").single().single())
            sql.execute("UPDATE cached_snapshots SET rev=4000000000001")
            MIGRATION_2_3.migrate(db)
            assertEquals(listOf(null, null, null), rows("SELECT messageId,sessionId,tools FROM chat_messages").single())
            sql.execute("UPDATE chat_messages SET messageId='m',sessionId='a',tools='search'")
            MIGRATION_3_4.migrate(db)
        }
    }

    @Test fun retractionsRemoveContentOnlyInTheNamedSession() {
        migrate()
        sql.execute("UPDATE chat_messages SET attachmentsJson='private', blocksJson='private'")
        sql.execute("INSERT INTO chat_messages(localId,sessionId,sessionSeq,role,text,status,createdAtMs,updatedAtMs) VALUES('other','b',42,'user','keep','CONFIRMED',1,2)")
        val db = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java)) { _, method, args ->
            check(method.name == "execSQL")
            connection.prepareStatement(args[0] as String).use { statement ->
                (args[1] as Array<*>).forEachIndexed { i, value -> statement.setObject(i + 1, value) }
                statement.executeUpdate()
            }
            null
        } as SupportSQLiteDatabase
        db.removeRetracted("a", setOf(42L))
        assertEquals(listOf(listOf("b", "keep", null, null)), rows("SELECT sessionId,text,attachmentsJson,blocksJson FROM chat_messages"))
    }

    @Test fun upgradesPreserveMessagesDraftsRevisionsAndIndependentCursors() {
        migrate()
        assertEquals(listOf("home","{}","1","old","4000000000001","LIVE"), rows("SELECT * FROM cached_snapshots").single())
        assertEquals(listOf("local","42","r","user","草稿","PENDING","1","2","m","a","search",null,null,null,null),
            rows("SELECT * FROM chat_messages").single())
        assertEquals(listOf("r","CHAT_SEND","app/chat/send","{}","2","3","1","offline","SENDING","10","50",null,null,null),
            rows("SELECT * FROM outbox_queue").single())
        fun schema(table: String) = rows("SELECT name,type,`notnull`,pk FROM pragma_table_info('$table')").map { it.joinToString(" ") }
        assertEquals(listOf("messageId TEXT 0 0", "sessionId TEXT 0 0", "tools TEXT 0 0", "kind TEXT 0 0",
            "blocksJson TEXT 0 0", "attachmentsJson TEXT 0 0", "lastFrameSeq INTEGER 0 0"), schema("chat_messages").drop(8))
        assertEquals(listOf("undoUntilMs INTEGER 0 0", "expectedRevision INTEGER 0 0", "operationId TEXT 0 0"),
            schema("outbox_queue").drop(11))
        assertEquals(listOf("sessionId TEXT 1 1", "newestSeq INTEGER 1 0"), schema("chat_sync_state"))
        sql.execute("INSERT INTO chat_sync_state VALUES('a',42),('b',17)")
        sql.execute("INSERT OR REPLACE INTO chat_sync_state VALUES('a',43)")
        assertEquals(listOf(listOf("a","43"), listOf("b","17")), rows("SELECT * FROM chat_sync_state ORDER BY sessionId"))
    }

    // @Query is binary-retained. Execute its actual SQL, including predicates and ordering.
    @Test fun queueSelectsOnlyDueRowsAndClaimsOnceUntilRecovery() {
        migrate()
        val dao = ClassNode()
        OutboxDao::class.java.getResourceAsStream("OutboxDao.class")!!.use { ClassReader(it).accept(dao, ClassReader.SKIP_CODE) }
        fun query(name: String, now: Int = 50, id: String = "held"): String {
            val annotation = dao.methods.single { it.name == name }.invisibleAnnotations.single { it.desc == "Landroidx/room/Query;" }
            return (annotation.values[1] as String).replace(":now", now.toString()).replace(":id", "'$id'")
        }
        for (state in listOf("QUEUED", "FAILED", "CONFLICT")) {
            sql.execute("""INSERT INTO outbox_queue(clientRequestId,kind,endpoint,payloadJson,attemptCount,status,createdAtMs,nextRetryAtMs)
                VALUES('$state','HELD','calendar','{}',0,'$state',8,50)""")
        }
        sql.execute("""INSERT INTO outbox_queue(clientRequestId,kind,endpoint,payloadJson,attemptCount,status,createdAtMs,nextRetryAtMs,undoUntilMs)
            VALUES('held','HELD','calendar','{}',0,'QUEUED',9,0,50),('cancel','HELD','calendar','{}',0,'QUEUED',9,0,50)""")
        assertTrue(rows(query("pending", 49)).isEmpty())
        assertEquals(0, sql.executeUpdate(query("claim", 49)))
        assertEquals(0, sql.executeUpdate(query("claim", 49, "QUEUED")))
        assertEquals(1, sql.executeUpdate(query("cancelHeld", 49, "cancel")))
        assertEquals(0, sql.executeUpdate(query("cancelHeld")))
        assertEquals(listOf("QUEUED", "held", "r"), rows(query("pending")).map { it.first() })
        assertEquals(1, sql.executeUpdate(query("claim")))
        assertEquals(0, sql.executeUpdate(query("claim")))
        assertEquals(0, sql.executeUpdate(query("recover", id = "FAILED")))
        assertEquals(1, sql.executeUpdate(query("recover", id = "r")))
        assertEquals(1, sql.executeUpdate(query("claim", id = "r")))
        assertEquals("SENDING", rows("SELECT status FROM outbox_queue WHERE clientRequestId='r'").single().single())
    }
}
