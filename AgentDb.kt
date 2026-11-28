package com.focuslock.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * kind: reminder | alarm | todo | digest.
 * For todos, anchor holds the due time (0 = no deadline) and fireAt is the next ping (0 = none left).
 * rep: "2d", "1w", "1M", "1y" (every N days/weeks/months/years). days: Calendar day numbers "2,3,4,5,6" (1 = Sunday).
 */
class Item(
    val id: Long, val kind: String, var text: String, var fireAt: Long,
    var rep: String, var anchor: Long, var k: Int, var days: String, var done: Boolean, var extra: String
)

class Expense(val id: Long, val ts: Long, val amount: Double, val category: String, val note: String, val type: String)

class AgentDb private constructor(c: Context) : SQLiteOpenHelper(c.applicationContext, "agent.db", null, 2) {
    companion object {
        @Volatile
        private var inst: AgentDb? = null

        fun get(c: Context): AgentDb {
            val i = inst
            if (i != null) return i
            synchronized(AgentDb::class.java) {
                val j = inst
                if (j != null) return j
                val n = AgentDb(c)
                inst = n
                return n
            }
        }
    }

    private val cols = "id,kind,text,fire_at,rep,anchor,k,days,done,extra"

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE items (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT, text TEXT, fire_at INTEGER, rep TEXT, anchor INTEGER, k INTEGER, days TEXT, done INTEGER, extra TEXT)")
        db.execSQL("CREATE TABLE expenses (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, amount REAL, category TEXT, note TEXT, type TEXT)")
        createV2(db)
    }

    private fun createV2(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS lists (id INTEGER PRIMARY KEY AUTOINCREMENT, list TEXT, text TEXT, done INTEGER)")
        db.execSQL("CREATE TABLE IF NOT EXISTS ledger (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, person TEXT, amount REAL, note TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createV2(db)
    }

    private fun toItem(cur: Cursor): Item = Item(
        cur.getLong(0), cur.getString(1) ?: "", cur.getString(2) ?: "", cur.getLong(3),
        cur.getString(4) ?: "", cur.getLong(5), cur.getInt(6), cur.getString(7) ?: "",
        cur.getInt(8) == 1, cur.getString(9) ?: ""
    )

    fun addItem(kind: String, text: String, fireAt: Long, rep: String = "", days: String = "", extra: String = ""): Long {
        val v = ContentValues()
        v.put("kind", kind)
        v.put("text", text)
        v.put("fire_at", fireAt)
        v.put("rep", rep)
        v.put("anchor", fireAt)
        v.put("k", 0)
        v.put("days", days)
        v.put("done", 0)
        v.put("extra", extra)
        return writableDatabase.insert("items", null, v)
    }

    fun item(id: Long): Item? {
        val cur = readableDatabase.rawQuery("SELECT $cols FROM items WHERE id=?", arrayOf(id.toString()))
        try {
            return if (cur.moveToFirst()) toItem(cur) else null
        } finally {
            cur.close()
        }
    }

    fun items(kind: String): List<Item> {
        val out = ArrayList<Item>()
        val key = if (kind == "todo") "anchor" else "fire_at"
        val cur = readableDatabase.rawQuery(
            "SELECT $cols FROM items WHERE kind=? AND done=0 ORDER BY CASE WHEN $key=0 THEN 1 ELSE 0 END, $key, id",
            arrayOf(kind)
        )
        try {
            while (cur.moveToNext()) out.add(toItem(cur))
        } finally {
            cur.close()
        }
        return out
    }

    fun linked(extra: String): List<Item> {
        val out = ArrayList<Item>()
        val cur = readableDatabase.rawQuery("SELECT $cols FROM items WHERE extra=? AND done=0", arrayOf(extra))
        try {
            while (cur.moveToNext()) out.add(toItem(cur))
        } finally {
            cur.close()
        }
        return out
    }

    fun pending(): List<Item> {
        val out = ArrayList<Item>()
        val cur = readableDatabase.rawQuery("SELECT $cols FROM items WHERE done=0 AND fire_at>0", null)
        try {
            while (cur.moveToNext()) out.add(toItem(cur))
        } finally {
            cur.close()
        }
        return out
    }

    fun update(x: Item) {
        val v = ContentValues()
        v.put("text", x.text)
        v.put("fire_at", x.fireAt)
        v.put("rep", x.rep)
        v.put("anchor", x.anchor)
        v.put("k", x.k)
        v.put("days", x.days)
        v.put("done", if (x.done) 1 else 0)
        v.put("extra", x.extra)
        writableDatabase.update("items", v, "id=?", arrayOf(x.id.toString()))
    }

    fun markDone(id: Long) {
        val v = ContentValues()
        v.put("done", 1)
        writableDatabase.update("items", v, "id=?", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        writableDatabase.delete("items", "id=?", arrayOf(id.toString()))
    }

    // ---- expenses ----
    fun addExpense(ts: Long, amount: Double, category: String, note: String, type: String): Long {
        val v = ContentValues()
        v.put("ts", ts)
        v.put("amount", amount)
        v.put("category", category)
        v.put("note", note)
        v.put("type", type)
        return writableDatabase.insert("expenses", null, v)
    }

    fun deleteExpense(id: Long) {
        writableDatabase.delete("expenses", "id=?", arrayOf(id.toString()))
    }

    fun lastExpense(): Expense? {
        val cur = readableDatabase.rawQuery("SELECT id,ts,amount,category,note,type FROM expenses ORDER BY id DESC LIMIT 1", null)
        try {
            return if (cur.moveToFirst()) Expense(cur.getLong(0), cur.getLong(1), cur.getDouble(2), cur.getString(3) ?: "", cur.getString(4) ?: "", cur.getString(5) ?: "expense") else null
        } finally {
            cur.close()
        }
    }

    fun expensesBetween(from: Long, to: Long): List<Expense> {
        val out = ArrayList<Expense>()
        val cur = readableDatabase.rawQuery(
            "SELECT id,ts,amount,category,note,type FROM expenses WHERE ts>=? AND ts<? ORDER BY ts",
            arrayOf(from.toString(), to.toString())
        )
        try {
            while (cur.moveToNext()) out.add(Expense(cur.getLong(0), cur.getLong(1), cur.getDouble(2), cur.getString(3) ?: "", cur.getString(4) ?: "", cur.getString(5) ?: "expense"))
        } finally {
            cur.close()
        }
        return out
    }

    // ---- lists (shopping, notes, anything) ----
    fun addListItem(list: String, text: String): Long {
        val v = ContentValues()
        v.put("list", list)
        v.put("text", text)
        v.put("done", 0)
        return writableDatabase.insert("lists", null, v)
    }

    fun listNames(): List<String> {
        val out = ArrayList<String>()
        val cur = readableDatabase.rawQuery("SELECT DISTINCT list FROM lists WHERE done=0 ORDER BY list", null)
        try {
            while (cur.moveToNext()) out.add(cur.getString(0) ?: "")
        } finally {
            cur.close()
        }
        return out
    }

    fun listEntries(list: String): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        val cur = readableDatabase.rawQuery("SELECT id,text FROM lists WHERE done=0 AND lower(list)=lower(?) ORDER BY id", arrayOf(list))
        try {
            while (cur.moveToNext()) out.add(Pair(cur.getLong(0), cur.getString(1) ?: ""))
        } finally {
            cur.close()
        }
        return out
    }

    fun removeListEntry(id: Long) {
        writableDatabase.delete("lists", "id=?", arrayOf(id.toString()))
    }

    fun clearList(list: String) {
        writableDatabase.delete("lists", "lower(list)=lower(?)", arrayOf(list))
    }

    // ---- ledger: positive = they owe you, negative = you owe them ----
    fun addLedger(ts: Long, person: String, amount: Double, note: String) {
        val v = ContentValues()
        v.put("ts", ts)
        v.put("person", person)
        v.put("amount", amount)
        v.put("note", note)
        writableDatabase.insert("ledger", null, v)
    }

    fun ledgerTotals(): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        val cur = readableDatabase.rawQuery("SELECT person, SUM(amount) FROM ledger GROUP BY lower(person)", null)
        try {
            while (cur.moveToNext()) {
                val t = cur.getDouble(1)
                if (Math.abs(t) > 0.001) out.add(Pair(cur.getString(0) ?: "", t))
            }
        } finally {
            cur.close()
        }
        return out
    }

    fun settleLedger(person: String): Int = writableDatabase.delete("ledger", "lower(person)=lower(?)", arrayOf(person))

    // ---- backup and restore ----
    private fun dumpTable(name: String, cols: List<String>): JSONArray {
        val a = JSONArray()
        val cur = readableDatabase.rawQuery("SELECT " + cols.joinToString(",") + " FROM " + name, null)
        try {
            while (cur.moveToNext()) {
                val o = JSONObject()
                for ((i, c) in cols.withIndex()) {
                    when (cur.getType(i)) {
                        Cursor.FIELD_TYPE_INTEGER -> o.put(c, cur.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> o.put(c, cur.getDouble(i))
                        Cursor.FIELD_TYPE_NULL -> {}
                        else -> o.put(c, cur.getString(i))
                    }
                }
                a.put(o)
            }
        } finally {
            cur.close()
        }
        return a
    }

    private val tableCols = mapOf(
        "items" to listOf("id", "kind", "text", "fire_at", "rep", "anchor", "k", "days", "done", "extra"),
        "expenses" to listOf("id", "ts", "amount", "category", "note", "type"),
        "lists" to listOf("id", "list", "text", "done"),
        "ledger" to listOf("id", "ts", "person", "amount", "note")
    )

    fun dump(): JSONObject {
        val o = JSONObject()
        o.put("version", 1)
        for ((t, cols) in tableCols) o.put(t, dumpTable(t, cols))
        return o
    }

    fun restore(j: JSONObject) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((t, cols) in tableCols) {
                db.delete(t, null, null)
                val a = j.optJSONArray(t) ?: continue
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val v = ContentValues()
                    for (c in cols) {
                        if (!o.has(c)) continue
                        val x = o.get(c)
                        when (x) {
                            is Int -> v.put(c, x)
                            is Long -> v.put(c, x)
                            is Double -> v.put(c, x)
                            else -> v.put(c, x.toString())
                        }
                    }
                    db.insert(t, null, v)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
