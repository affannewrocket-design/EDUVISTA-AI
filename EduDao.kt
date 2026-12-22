package com.eduvista.max.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao interface EduDao {
    @Query("SELECT * FROM books ORDER BY importedAt DESC") fun observeBooks(): Flow<List<BookEntity>>
    @Query("SELECT * FROM books WHERE id=:id") suspend fun book(id: String): BookEntity?
    @Query("SELECT * FROM books WHERE sha256=:hash LIMIT 1") suspend fun duplicate(hash: String): BookEntity?
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertBook(book: BookEntity)
    @Update suspend fun updateBook(book: BookEntity)
    @Query("DELETE FROM books WHERE id=:id") suspend fun deleteBook(id: String)
    // These tables intentionally use explicit cleanup because progress tables are keyed by book/chapter IDs.
    @Query("DELETE FROM learning_progress WHERE bookId=:bookId") suspend fun deleteLearningProgressForBook(bookId: String)
    @Query("DELETE FROM stage_progress WHERE bookId=:bookId") suspend fun deleteStageProgressForBook(bookId: String)
    @Query("DELETE FROM exam_attempts WHERE bookId=:bookId") suspend fun deleteExamAttemptsForBook(bookId: String)
    @Query("DELETE FROM chapters WHERE bookId=:bookId") suspend fun deleteChaptersForBook(bookId: String)
    @Query("DELETE FROM extracted_pages WHERE bookId=:bookId") suspend fun deletePagesForBook(bookId: String)
    @Transaction
    suspend fun deleteBookAndProgress(bookId: String) {
        deleteLearningProgressForBook(bookId)
        deleteStageProgressForBook(bookId)
        deleteExamAttemptsForBook(bookId)
        deleteBook(bookId)
    }
    @Query("SELECT * FROM chapters WHERE bookId=:bookId ORDER BY startPage") fun observeChapters(bookId: String): Flow<List<ChapterEntity>>
    @Query("SELECT * FROM chapters WHERE bookId=:bookId ORDER BY startPage") suspend fun chapters(bookId: String): List<ChapterEntity>
    @Query("SELECT * FROM chapters WHERE id=:id LIMIT 1") suspend fun chapter(id: String): ChapterEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertChapters(chapters: List<ChapterEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertPages(pages: List<ExtractedPageEntity>)
    @Query("SELECT * FROM extracted_pages WHERE bookId=:bookId ORDER BY pageNumber") fun observePages(bookId: String): Flow<List<ExtractedPageEntity>>
    @Query("SELECT * FROM learning_progress WHERE bookId=:bookId AND chapterId=:chapterId") fun observeProgress(bookId: String, chapterId: String): Flow<LearningProgressEntity?>
    @Query("SELECT * FROM learning_progress WHERE bookId=:bookId AND chapterId=:chapterId") fun observeLearningProgress(bookId: String, chapterId: String): Flow<LearningProgressEntity?>
    @Query("SELECT * FROM stage_progress WHERE bookId=:bookId AND chapterId=:chapterId") suspend fun stages(bookId: String, chapterId: String): List<StageProgressEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveProgress(progress: LearningProgressEntity)
    @Query("SELECT * FROM stage_progress WHERE bookId=:bookId AND chapterId=:chapterId") fun observeStages(bookId: String, chapterId: String): Flow<List<StageProgressEntity>>
    @Query("SELECT * FROM stage_progress WHERE bookId=:bookId") fun observeBookStages(bookId: String): Flow<List<StageProgressEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveStage(stage: StageProgressEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveNote(note: NoteEntity)
    @Query("SELECT * FROM notes WHERE chapterId=:chapterId") fun observeNote(chapterId: String): Flow<NoteEntity?>
    @Insert suspend fun saveExam(attempt: ExamAttemptEntity)
}
