package com.homeboundlabs.trace.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.migration.Migration
import kotlinx.coroutines.flow.Flow

/**
 * A bill split by clinking phones. Kept only on this phone, like everything else.
 *
 * [iPaid] true: this phone paid and friends owe their shares ([SplitMember] rows, one per friend).
 * False: someone else paid; [payerName] and [payerAvatar] say who, and [myShareMinor] is what the
 * user owes them. A split is settled once every share is paid back.
 */
@Entity(tableName = "splits", indices = [Index("createdAt")])
data class Split(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val totalMinor: Long,
    val people: Int,
    val myShareMinor: Long,
    val iPaid: Boolean,
    val payerName: String,
    val payerAvatar: Int,
    val createdAt: Long,
    /** When the user marked their own share paid back (only for splits someone else paid). */
    val settledAt: Long? = null,
    /** The spending entry this split added, so Undo can take it back out. */
    val expenseId: Long? = null,
)

/** A friend's seat in a split this phone paid for. */
@Entity(
    tableName = "split_members",
    indices = [Index("splitId")],
    foreignKeys = [ForeignKey(entity = Split::class, parentColumns = ["id"], childColumns = ["splitId"], onDelete = ForeignKey.CASCADE)],
)
data class SplitMember(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val splitId: Long,
    val name: String,
    val avatar: Int,
    val shareMinor: Long,
    val paidAt: Long? = null,
)

/** A split with its friends, for the list. */
data class SplitWithMembers(val split: Split, val members: List<SplitMember>) {
    val settled: Boolean get() = if (split.iPaid) members.all { it.paidAt != null } else split.settledAt != null
    /** What is still coming back to the user (positive) or still owed by them (negative). */
    val openMinor: Long get() = when {
        split.iPaid -> members.filter { it.paidAt == null }.sumOf { it.shareMinor }
        split.settledAt == null -> -split.myShareMinor
        else -> 0
    }
    val paidCount: Int get() = members.count { it.paidAt != null }
}

@Dao
interface SplitDao {
    @Query("SELECT * FROM splits ORDER BY createdAt DESC")
    fun observeSplits(): Flow<List<Split>>

    @Query("SELECT * FROM split_members ORDER BY id")
    fun observeMembers(): Flow<List<SplitMember>>

    @Insert
    suspend fun insert(s: Split): Long

    @Insert
    suspend fun insertMembers(m: List<SplitMember>)

    @Query("UPDATE split_members SET paidAt = :at WHERE id = :id")
    suspend fun setMemberPaid(id: Long, at: Long?)

    @Query("UPDATE splits SET settledAt = :at WHERE id = :id")
    suspend fun setSettled(id: Long, at: Long?)

    @Query("SELECT * FROM splits WHERE id = :id")
    suspend fun get(id: Long): Split?

    @Query("DELETE FROM split_members WHERE splitId = :id")
    suspend fun deleteMembersOf(id: Long)

    @Query("DELETE FROM splits WHERE id = :id")
    suspend fun deleteRow(id: Long)

    /** Removes a split and its seats (by hand, so it never depends on SQLite's foreign-key setting). */
    @Transaction
    suspend fun delete(id: Long) {
        deleteMembersOf(id)
        deleteRow(id)
    }

    @Transaction
    suspend fun insertWithMembers(s: Split, members: List<SplitMember>): Long {
        val id = insert(s)
        insertMembers(members.map { it.copy(splitId = id) })
        return id
    }
}

/** v7 → v8: splits, from clinking phones. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `splits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                "`totalMinor` INTEGER NOT NULL, `people` INTEGER NOT NULL, `myShareMinor` INTEGER NOT NULL, `iPaid` INTEGER NOT NULL, " +
                "`payerName` TEXT NOT NULL, `payerAvatar` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `settledAt` INTEGER, `expenseId` INTEGER)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_splits_createdAt` ON `splits` (`createdAt`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `split_members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `splitId` INTEGER NOT NULL, " +
                "`name` TEXT NOT NULL, `avatar` INTEGER NOT NULL, `shareMinor` INTEGER NOT NULL, `paidAt` INTEGER, " +
                "FOREIGN KEY(`splitId`) REFERENCES `splits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_split_members_splitId` ON `split_members` (`splitId`)")
    }
}
