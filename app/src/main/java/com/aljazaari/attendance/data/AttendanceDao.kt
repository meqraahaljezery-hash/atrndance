package com.aljazaari.attendance.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AttendanceDao {

    @Query("SELECT * FROM attendance ORDER BY timestamp DESC")
    fun observeAllAttendance(): Flow<List<AttendanceEntity>>

    @Query("SELECT * FROM attendance ORDER BY timestamp DESC")
    suspend fun getAllAttendance(): List<AttendanceEntity>

    @Query("SELECT * FROM attendance WHERE date_key = :dateKey ORDER BY timestamp DESC")
    fun observeAttendanceByDate(dateKey: String): Flow<List<AttendanceEntity>>

    @Query("SELECT * FROM attendance WHERE student_id = :studentId AND date_key = :dateKey LIMIT 1")
    suspend fun getRecordForStudentOnDate(studentId: Long, dateKey: String): AttendanceEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAttendance(record: AttendanceEntity): Long

    @Delete
    suspend fun deleteAttendance(record: AttendanceEntity)
}
