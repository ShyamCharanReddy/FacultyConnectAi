package com.facultyconnect.ai.domain.model

data class Subject(
    val code: String,
    val name: String,
    val description: String = "",
    val createdBy: String = "Prof. Sharma",
    val createdAt: Long = System.currentTimeMillis()
)
