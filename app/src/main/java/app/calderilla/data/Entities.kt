package app.calderilla.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Versión de una fila. Gana siempre la mayor; si dos móviles editan en el mismo instante,
 * desempata el identificador del móvil, de modo que ambos llegan al mismo resultado.
 */
data class Version(val stamp: Long, val editor: String) : Comparable<Version> {
    override fun compareTo(other: Version): Int = compareValuesBy(this, other, Version::stamp, Version::editor)
}

/** Fila que viaja entre móviles. Borrar es marcar [deleted], para que el borrado también se sincronice. */
sealed interface Syncable {
    val id: String
    val deleted: Boolean
    val stamp: Long
    val editor: String
    val version: Version get() = Version(stamp, editor)
}

@Entity(tableName = "expense", indices = [Index("day")])
data class Expense(
    @PrimaryKey override val id: String,
    /** En centésimas de la moneda de la app. */
    val amount: Long,
    val categoryId: String,
    val note: String,
    /** Día natural del gasto (LocalDate.toEpochDay). */
    val day: Long,
    val createdAt: Long,
    /** Identificador del móvil donde se anotó. */
    val createdBy: String,
    override val deleted: Boolean = false,
    override val stamp: Long = 0,
    override val editor: String = "",
    /** Fuera de la lista, pero sigue contando en todos los totales. */
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
) : Syncable

@Entity(tableName = "category")
data class Category(
    @PrimaryKey override val id: String,
    val name: String,
    val emoji: String,
    /** Índice en la paleta de la app. */
    val color: Int,
    val position: Int,
    override val deleted: Boolean = false,
    override val stamp: Long = 0,
    override val editor: String = "",
) : Syncable

/** Límite mensual de una categoría. Va en su propia tabla para que editar la categoría no lo pise. */
@Entity(tableName = "budget")
data class Budget(
    /** El de la categoría. */
    @PrimaryKey override val id: String,
    val amount: Long,
    override val deleted: Boolean = false,
    override val stamp: Long = 0,
    override val editor: String = "",
) : Syncable

/** Gasto que se anota solo cada [everyMonths] meses. */
@Entity(tableName = "recurring")
data class Recurring(
    @PrimaryKey override val id: String,
    val amount: Long,
    val categoryId: String,
    val note: String,
    /** Primer día en que se anota (LocalDate.toEpochDay); los demás se cuentan desde él. */
    val start: Long,
    val everyMonths: Int,
    val createdBy: String,
    override val deleted: Boolean = false,
    override val stamp: Long = 0,
    override val editor: String = "",
) : Syncable

/** Móvil vinculado. No se sincroniza: cada móvil guarda sus propios vínculos. */
@Entity(tableName = "peer")
data class Peer(
    @PrimaryKey val id: String,
    val name: String,
    /** Clave compartida en Base64, entregada una sola vez dentro del código QR. */
    val key: String,
    val host: String?,
    val port: Int,
    val lastSync: Long?,
)

/** Identificadores fijos: dos móviles recién instalados deben tener las mismas categorías, no duplicados. */
val defaultCategories = listOf(
    Category("super", "Súper", "🛒", 0, 0),
    Category("comer-fuera", "Comer fuera", "🍽️", 1, 1),
    Category("cafe", "Café", "☕", 2, 2),
    Category("transporte", "Transporte", "🚌", 3, 3),
    Category("casa", "Casa", "🏠", 4, 4),
    Category("salud", "Salud", "💊", 5, 5),
    Category("ocio", "Ocio", "🎟️", 6, 6),
    Category("otros", "Otros", "📦", 7, 7),
)
