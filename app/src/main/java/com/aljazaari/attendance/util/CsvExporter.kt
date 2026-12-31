package com.aljazaari.attendance.util

import android.content.Context
import android.net.Uri
import com.aljazaari.attendance.data.AttendanceEntity
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CsvExporter {

    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)
    private val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)

    fun defaultFileName(): String {
        val today = dateFormatter.format(Date())
        return "attendance_$today.csv"
    }

    fun writeAttendanceCsv(
        context: Context,
        uri: Uri,
        records: List<AttendanceEntity>
    ): Result<Unit> {
        return runCatching {
            val outputStream = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("تعذر فتح مسار الحفظ المحدد")

            outputStream.use { stream ->
                // إضافة UTF-8 BOM حتى تظهر الأحرف العربية بشكل صحيح في Microsoft Excel
                stream.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))

                OutputStreamWriter(stream, StandardCharsets.UTF_8).use { writer ->
                    writer.appendLine("رقم التسلسل,اسم الطالب,رقم التسجيل,التاريخ,الوقت,الحالة,نسبة التطابق")

                    records.forEachIndexed { index, record ->
                        val dateObj = Date(record.timestamp)
                        val dateStr = dateFormatter.format(dateObj)
                        val timeStr = timeFormatter.format(dateObj)
                        val similarityPercent = String.format(
                            Locale.ENGLISH,
                            "%.1f%%",
                            record.similarity * 100f
                        )

                        val row = listOf(
                            (index + 1).toString(),
                            escapeCsv(record.studentName),
                            escapeCsv(record.registrationNumber),
                            dateStr,
                            timeStr,
                            escapeCsv(record.status),
                            similarityPercent
                        ).joinToString(",")

                        writer.appendLine(row)
                    }
                    writer.flush()
                }
            }
        }
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') ||
            value.contains('"') ||
            value.contains('\n') ||
            value.contains('\r')
        return if (needsQuotes) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }
}
