package com.example.auraenglish.admin

import com.example.auraenglish.admin.data.AdminStudentFilter
import com.example.auraenglish.admin.data.AdminStudentMapper
import com.example.auraenglish.admin.data.AdminStudentStatus
import com.example.auraenglish.admin.data.AdminStudentUiModel
import com.example.auraenglish.admin.data.filterAdminStudents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AdminStudentLogicTest {

    @Test
    fun isStudentAtRisk_detectsSevenDaysInactive_andIgnoresSuspended() {
        val today = LocalDate.of(2026, 12, 14)
        val nowMs = today.atStartOfDay(AdminStudentMapper.vnZone).toInstant().toEpochMilli()

        assertTrue(AdminStudentMapper.isStudentAtRisk(false, "2026-12-07", nowMs, today))
        assertFalse(AdminStudentMapper.isStudentAtRisk(false, "2026-12-08", nowMs, today))
        assertFalse(AdminStudentMapper.isStudentAtRisk(true, "2026-12-01", nowMs, today))
    }

    @Test
    fun filterAdminStudents_filtersByStatusAndSearchQuery() {
        val students = listOf(
            AdminStudentUiModel("1", "Nguyễn An", "an@gmail.com", "NA", "TOEIC", 5, 20, 4, "Hôm nay", "01/12/2026"),
            AdminStudentUiModel("2", "Trần Bình", "binh@gmail.com", "TB", "IELTS", 2, 20, 0, "10 ngày trước", "01/11/2026", isAtRisk = true),
            AdminStudentUiModel("3", "Lê Cường", "cuong@gmail.com", "LC", "TOEIC", 1, 20, 0, "20 ngày trước", "01/10/2026", isSuspended = true)
        )

        assertEquals(1, filterAdminStudents(students, AdminStudentFilter.ACTIVE, "").size)
        assertEquals(AdminStudentStatus.AT_RISK, filterAdminStudents(students, AdminStudentFilter.AT_RISK, "").first().status)
        assertEquals("3", filterAdminStudents(students, AdminStudentFilter.SUSPENDED, "cuong").first().id)
        assertEquals("1", filterAdminStudents(students, AdminStudentFilter.ALL, "Nguyễn An").first().id)
    }
}
