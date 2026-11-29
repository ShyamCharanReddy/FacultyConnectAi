package com.facultyconnect.ai.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.User
import com.facultyconnect.ai.domain.model.UserRole

@Entity(tableName = "users", indices = [Index(value = ["email"], unique = true)])
data class UserEntity(
    @PrimaryKey val id: String,
    val fullName: String,
    val email: String,
    val passwordHash: String, // SHA-256 salted hash via java.security.MessageDigest
    val role: String,         // "STUDENT" | "FACULTY"
    val departmentOrCourse: String = "CS101",
    val createdAt: Long = System.currentTimeMillis()
)

fun UserEntity.toDomain(): User = User(
    id = id,
    fullName = fullName,
    email = email,
    role = UserRole.entries.firstOrNull { it.name == role } ?: UserRole.STUDENT,
    departmentOrCourse = departmentOrCourse,
    createdAt = createdAt
)
