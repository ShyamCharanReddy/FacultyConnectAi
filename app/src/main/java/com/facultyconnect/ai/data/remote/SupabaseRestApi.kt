package com.facultyconnect.ai.data.remote

import com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementCommentDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAnswerDto
import com.facultyconnect.ai.data.remote.dto.SupabaseFolderCommentDto
import com.facultyconnect.ai.data.remote.dto.SupabasePublicUserProfileDto
import com.facultyconnect.ai.data.remote.dto.SupabaseQuestionDto
import com.facultyconnect.ai.data.remote.dto.SupabaseStudentQueryLogDto
import com.facultyconnect.ai.data.remote.dto.SupabaseStudyMaterialDto
import com.facultyconnect.ai.data.remote.dto.SupabaseSubjectDto
import com.facultyconnect.ai.data.remote.dto.SupabaseVerifyInviteRequest
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface SupabaseRestApi {

    @GET("rest/v1/users")
    suspend fun fetchPublicUser(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("id") idFilter: String,
        @Query("select") select: String = "*"
    ): List<SupabasePublicUserProfileDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/users")
    suspend fun upsertPublicUser(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabasePublicUserProfileDto>
    ): Response<Unit>

    @POST("rest/v1/rpc/verify_faculty_invite")
    suspend fun verifyFacultyInvite(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body request: SupabaseVerifyInviteRequest
    ): Response<Boolean>

    @GET("rest/v1/subjects")
    suspend fun fetchSubjects(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("select") select: String = "*"
    ): List<SupabaseSubjectDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/subjects")
    suspend fun upsertSubjects(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabaseSubjectDto>
    ): Response<Unit>

    @DELETE("rest/v1/subjects")
    suspend fun deleteSubject(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("code") codeFilter: String
    ): Response<Unit>

    @GET("rest/v1/study_materials")
    suspend fun fetchStudyMaterials(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("select") select: String = "*"
    ): List<SupabaseStudyMaterialDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/study_materials")
    suspend fun upsertStudyMaterials(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabaseStudyMaterialDto>
    ): Response<Unit>

    @DELETE("rest/v1/study_materials")
    suspend fun deleteStudyMaterial(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    @Headers("x-upsert: true")
    @POST("storage/v1/object/study-materials/{objectPath}")
    suspend fun uploadStudyMaterialFile(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Path("objectPath", encoded = true) objectPath: String,
        @Body body: RequestBody
    ): Response<Unit>

    @Streaming
    @GET("storage/v1/object/authenticated/study-materials/{objectPath}")
    suspend fun downloadStudyMaterialFile(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Path("objectPath", encoded = true) objectPath: String
    ): Response<ResponseBody>

    @DELETE("storage/v1/object/study-materials/{objectPath}")
    suspend fun deleteStudyMaterialFile(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Path("objectPath", encoded = true) objectPath: String
    ): Response<Unit>

    @GET("rest/v1/questions")
    suspend fun fetchQuestions(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("select") select: String = "*"
    ): List<SupabaseQuestionDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/questions")
    suspend fun upsertQuestions(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabaseQuestionDto>
    ): Response<Unit>

    @DELETE("rest/v1/questions")
    suspend fun deleteQuestion(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    @GET("rest/v1/answers")
    suspend fun fetchAnswers(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("select") select: String = "*"
    ): List<SupabaseAnswerDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/answers")
    suspend fun upsertAnswers(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabaseAnswerDto>
    ): Response<Unit>

    @GET("rest/v1/folder_comments")
    suspend fun fetchFolderComments(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("select") select: String = "*"
    ): List<SupabaseFolderCommentDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/folder_comments")
    suspend fun upsertFolderComments(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabaseFolderCommentDto>
    ): Response<Unit>

    @DELETE("rest/v1/folder_comments")
    suspend fun deleteFolderComment(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    @GET("rest/v1/announcements")
    suspend fun fetchAnnouncements(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("select") select: String = "*"
    ): List<SupabaseAnnouncementDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/announcements")
    suspend fun upsertAnnouncements(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabaseAnnouncementDto>
    ): Response<Unit>

    @DELETE("rest/v1/announcements")
    suspend fun deleteAnnouncement(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("id") idFilter: String
    ): Response<Unit>

    @GET("rest/v1/announcement_comments")
    suspend fun fetchAnnouncementComments(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("select") select: String = "*"
    ): List<SupabaseAnnouncementCommentDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/announcement_comments")
    suspend fun upsertAnnouncementComments(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabaseAnnouncementCommentDto>
    ): Response<Unit>

    @GET("rest/v1/student_query_logs")
    suspend fun fetchStudentQueryLogs(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Query("select") select: String = "*"
    ): List<SupabaseStudentQueryLogDto>

    @Headers("Prefer: resolution=merge-duplicates")
    @POST("rest/v1/student_query_logs")
    suspend fun upsertStudentQueryLogs(
        @Header("apikey") apiKey: String,
        @Header("Authorization") auth: String,
        @Body items: List<SupabaseStudentQueryLogDto>
    ): Response<Unit>
}
