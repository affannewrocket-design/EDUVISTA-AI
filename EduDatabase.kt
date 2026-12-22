package com.eduvista.max.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [BookEntity::class, ChapterEntity::class, ExtractedPageEntity::class, NoteEntity::class, QuestionEntity::class, LearningProgressEntity::class, StageProgressEntity::class, ExamAttemptEntity::class, UserSettingEntity::class], version = 1, exportSchema = true)
abstract class EduDatabase : RoomDatabase() {
    abstract fun dao(): EduDao
    companion object {
        @Volatile private var INSTANCE: EduDatabase? = null
        fun get(context: Context): EduDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, EduDatabase::class.java, "eduvista.db").build().also { INSTANCE = it }
        }
    }
}
