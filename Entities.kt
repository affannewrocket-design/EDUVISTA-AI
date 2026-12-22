package com.eduvista.max.data

import androidx.room.*

@Entity(tableName = "books", indices = [Index(value = ["sha256"], unique = true)])
data class BookEntity(
    @PrimaryKey val id: String, val title: String, val fileName: String, val filePath: String,
    val sha256: String, val pageCount: Int = 0, val extractionStatus: String = "Waiting",
    val extractionMessage: String = "", val importedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = 0L
)
@Entity(tableName = "chapters", foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)], indices = [Index("bookId")])
data class ChapterEntity(@PrimaryKey val id: String, val bookId: String, val title: String, val startPage: Int, val endPage: Int, val text: String)
@Entity(tableName = "extracted_pages", primaryKeys = ["bookId", "pageNumber"], foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)], indices = [Index("bookId")])
data class ExtractedPageEntity(val bookId: String, val pageNumber: Int, val text: String)
@Entity(tableName = "notes", foreignKeys = [ForeignKey(entity = ChapterEntity::class, parentColumns = ["id"], childColumns = ["chapterId"], onDelete = ForeignKey.CASCADE)], indices = [Index("chapterId")])
data class NoteEntity(@PrimaryKey val id: String, val chapterId: String, val content: String, val updatedAt: Long)
@Entity(tableName = "questions", foreignKeys = [ForeignKey(entity = ChapterEntity::class, parentColumns = ["id"], childColumns = ["chapterId"], onDelete = ForeignKey.CASCADE)], indices = [Index("chapterId")])
data class QuestionEntity(@PrimaryKey val id: String, val chapterId: String, val stage: String, val prompt: String, val sourcePage: Int, val answerKey: String = "")
@Entity(tableName = "learning_progress", primaryKeys = ["bookId", "chapterId"], indices = [Index("bookId")])
data class LearningProgressEntity(val bookId: String, val chapterId: String, val completedStages: String = "", val currentStage: String = "VIDEO", val notePosition: Int = 0, val updatedAt: Long = System.currentTimeMillis())
@Entity(tableName = "stage_progress", primaryKeys = ["bookId", "chapterId", "stage"], indices = [Index("bookId", "chapterId")])
data class StageProgressEntity(val bookId: String, val chapterId: String, val stage: String, val completed: Boolean = false, val payload: String = "", val updatedAt: Long = System.currentTimeMillis())
@Entity(tableName = "exam_attempts", indices = [Index("bookId", "chapterId")])
data class ExamAttemptEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val bookId: String, val chapterId: String, val score: Double, val total: Double = 100.0, val answersJson: String, val submittedAt: Long = System.currentTimeMillis())
@Entity(tableName = "user_settings")
data class UserSettingEntity(@PrimaryKey val key: String, val value: String)
