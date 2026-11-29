package com.facultyconnect.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.Subject

@Entity(tableName = "subjects")
data class SubjectEntity(
    @PrimaryKey val code: String,
    val name: String,
    val description: String = "",
    val createdBy: String,
    val createdAt: Long = System.currentTimeMillis()
)

fun SubjectEntity.toDomain(): Subject = Subject(
    code = code,
    name = name,
    description = description,
    createdBy = createdBy,
    createdAt = createdAt
)

fun Subject.toEntity(): SubjectEntity = SubjectEntity(
    code = code,
    name = name,
    description = description,
    createdBy = createdBy,
    createdAt = createdAt
)
