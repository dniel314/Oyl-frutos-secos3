package cl.oyl.frutossecos.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import cl.oyl.frutossecos.data.local.entity.NotificationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationDao {
    @Insert
    suspend fun insert(notification: NotificationEntity): Long

    @Query("SELECT * FROM notifications WHERE userId = :userId ORDER BY createdAt DESC")
    fun observeForUser(userId: Long): Flow<List<NotificationEntity>>

    @Query("SELECT COUNT(*) FROM notifications WHERE userId = :userId AND read = 0")
    fun observeUnreadCount(userId: Long): Flow<Int>

    @Query("UPDATE notifications SET read = 1 WHERE userId = :userId AND id = :id")
    suspend fun markRead(userId: Long, id: Long)

    @Query("UPDATE notifications SET read = 1 WHERE userId = :userId")
    suspend fun markAllRead(userId: Long)

    @Upsert
    suspend fun upsertAll(notifications: List<NotificationEntity>)

    @Query("SELECT id FROM notifications WHERE userId = :userId")
    suspend fun idsForUser(userId: Long): List<Long>

    @Query("DELETE FROM notifications WHERE userId = :userId AND id NOT IN (:ids)")
    suspend fun deleteForUserNotIn(userId: Long, ids: List<Long>)
}
