package app.calderilla.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expense WHERE deleted = 0 AND day BETWEEN :from AND :to ORDER BY day DESC, createdAt DESC")
    fun between(from: Long, to: Long): Flow<List<Expense>>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM expense WHERE deleted = 0 AND day = :day")
    fun totalOn(day: Long): Flow<Long>

    @Query("SELECT * FROM expense WHERE deleted = 0 AND day BETWEEN :from AND :to")
    fun betweenNow(from: Long, to: Long): List<Expense>

    @Query("SELECT * FROM expense WHERE deleted = 0 ORDER BY day, createdAt")
    fun allLive(): List<Expense>

    @Query("SELECT * FROM expense WHERE deleted = 0 ORDER BY day DESC, createdAt DESC")
    fun observeLive(): Flow<List<Expense>>

    @Query("SELECT * FROM expense WHERE id = :id AND deleted = 0")
    fun observe(id: String): Flow<Expense?>

    @Query("SELECT * FROM expense")
    fun all(): List<Expense>

    @Query("SELECT * FROM expense WHERE id = :id")
    fun find(id: String): Expense?

    @Upsert
    fun put(expense: Expense)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category ORDER BY position, name")
    fun observeAll(): Flow<List<Category>>

    @Query("SELECT * FROM category")
    fun all(): List<Category>

    @Query("SELECT * FROM category WHERE id = :id")
    fun find(id: String): Category?

    @Upsert
    fun put(category: Category)

    @Query("SELECT COUNT(*) FROM category")
    fun count(): Int
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budget WHERE deleted = 0")
    fun observeLive(): Flow<List<Budget>>

    @Query("SELECT * FROM budget WHERE deleted = 0")
    fun live(): List<Budget>

    @Query("SELECT * FROM budget")
    fun all(): List<Budget>

    @Query("SELECT * FROM budget WHERE id = :id")
    fun find(id: String): Budget?

    @Upsert
    fun put(budget: Budget)
}

@Dao
interface RecurringDao {
    @Query("SELECT * FROM recurring WHERE deleted = 0 ORDER BY note, id")
    fun observeLive(): Flow<List<Recurring>>

    @Query("SELECT * FROM recurring WHERE deleted = 0")
    fun live(): List<Recurring>

    @Query("SELECT * FROM recurring")
    fun all(): List<Recurring>

    @Query("SELECT * FROM recurring WHERE id = :id")
    fun find(id: String): Recurring?

    @Upsert
    fun put(recurring: Recurring)
}

@Dao
interface PeerDao {
    @Query("SELECT * FROM peer ORDER BY name")
    fun observeAll(): Flow<List<Peer>>

    @Query("SELECT * FROM peer")
    fun all(): List<Peer>

    @Query("SELECT * FROM peer WHERE id = :id")
    fun find(id: String): Peer?

    @Upsert
    fun put(peer: Peer)

    @Query("UPDATE peer SET host = :host, port = :port WHERE id = :id")
    fun setAddress(id: String, host: String, port: Int)

    /** Sin [host] (sincronizado por Bluetooth) se conserva la última dirección conocida. */
    @Query("UPDATE peer SET name = :name, host = COALESCE(:host, host), port = :port, lastSync = :at WHERE id = :id")
    fun markSynced(id: String, name: String, host: String?, port: Int, at: Long)

    @Query("DELETE FROM peer WHERE id = :id")
    fun remove(id: String)
}

@Dao
interface StampDao {
    @Query(
        "SELECT MAX((SELECT COALESCE(MAX(stamp), 0) FROM expense), (SELECT COALESCE(MAX(stamp), 0) FROM category), " +
            "(SELECT COALESCE(MAX(stamp), 0) FROM budget), (SELECT COALESCE(MAX(stamp), 0) FROM recurring))",
    )
    fun latest(): Long

    /** Última edición hecha en este móvil, para saber si queda algo por enviar. */
    @Query(
        "SELECT MAX((SELECT COALESCE(MAX(stamp), 0) FROM expense WHERE editor = :editor), " +
            "(SELECT COALESCE(MAX(stamp), 0) FROM category WHERE editor = :editor), " +
            "(SELECT COALESCE(MAX(stamp), 0) FROM budget WHERE editor = :editor), " +
            "(SELECT COALESCE(MAX(stamp), 0) FROM recurring WHERE editor = :editor))",
    )
    fun latestBy(editor: String): Long
}

@Database(
    entities = [Expense::class, Category::class, Budget::class, Recurring::class, Peer::class],
    version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun expenses(): ExpenseDao
    abstract fun categories(): CategoryDao
    abstract fun budgets(): BudgetDao
    abstract fun recurring(): RecurringDao
    abstract fun peers(): PeerDao
    abstract fun stamps(): StampDao

    companion object {
        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "calderilla.db").build()
    }
}
