package com.aljazaari.attendance.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "attendance",
    foreignKeys = [
        ForeignKey(
            entity = StudentEntity::class,
            parentColumns = ["id"],
            childColumns = ["student_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["student_id"]),
        Index(value = ["student_id", "date_key"], unique = true)
    ]
)
data class AttendanceEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "student_id")
    val studentId: Long,

    @ColumnInfo(name = "student_name")
    val studentName: String,

    @ColumnInfo(name = "registration_number")
    val registrationNumber: String,

    @ColumnInfo(name = "timestamp")
    val timestamp: Long,

    @ColumnInfo(name = "date_key")
    val dateKey: String,

    @ColumnInfo(name = "status")
    val status: String,

    @ColumnInfo(name = "similarity")
    val similarity: Float
)
