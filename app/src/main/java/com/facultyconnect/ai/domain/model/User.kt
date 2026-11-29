package com.facultyconnect.ai.domain.model

data class User(
    val id: String,
    val fullName: String,
    val email: String,
    val role: UserRole,
    val departmentOrCourse: String = "CS101",
    val createdAt: Long = System.currentTimeMillis()
)
