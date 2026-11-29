package com.facultyconnect.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.facultyconnect.ai.data.local.entity.StudyMaterialEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StudyMaterialDao {
    @Query("SELECT * FROM study_materials ORDER BY updatedAt DESC")
    fun observeAllMaterials(): Flow<List<StudyMaterialEntity>>

    @Query("SELECT * FROM study_materials WHERE subjectCode = :subjectCode ORDER BY updatedAt DESC")
    fun observeMaterialsBySubject(subjectCode: String): Flow<List<StudyMaterialEntity>>

    @Query(
        """
        SELECT * FROM study_materials
        WHERE subjectCode = :subjectCode AND folderCategory = :folderCategory
        ORDER BY updatedAt DESC
        """
    )
    fun observeMaterialsBySubjectAndFolder(
        subjectCode: String,
        folderCategory: String
    ): Flow<List<StudyMaterialEntity>>

    @Query("SELECT * FROM study_materials WHERE subjectCode = :subjectCode ORDER BY updatedAt DESC")
    suspend fun getMaterialsBySubject(subjectCode: String): List<StudyMaterialEntity>

    @Query(
        """
        SELECT * FROM study_materials
        WHERE subjectCode = :subjectCode AND folderCategory = :folderCategory
        ORDER BY updatedAt DESC
        """
    )
    suspend fun getMaterialsBySubjectAndFolder(
        subjectCode: String,
        folderCategory: String
    ): List<StudyMaterialEntity>

    @Query("SELECT * FROM study_materials WHERE id = :id LIMIT 1")
    suspend fun getMaterialById(id: String): StudyMaterialEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMaterial(material: StudyMaterialEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMaterials(materials: List<StudyMaterialEntity>)

    @Update
    suspend fun updateMaterial(material: StudyMaterialEntity)

    @Query("DELETE FROM study_materials WHERE id = :id")
    suspend fun deleteMaterialById(id: String)

    @Query("DELETE FROM study_materials WHERE subjectCode = :subjectCode")
    suspend fun deleteMaterialsBySubject(subjectCode: String)

    @Query("UPDATE study_materials SET isDownloaded = :downloaded WHERE id = :materialId")
    suspend fun updateDownloadedState(materialId: String, downloaded: Boolean)

    @Query("SELECT COUNT(*) FROM study_materials")
    suspend fun countMaterials(): Int
}
