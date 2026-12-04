package ru.school.banner.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [Lesson::class],
    version = 1,
    exportSchema = false,
)
abstract class BannerDatabase : RoomDatabase() {

    abstract fun lessonDao(): LessonDao

    companion object {
        fun build(context: Context): BannerDatabase =
            Room.databaseBuilder(context.applicationContext, BannerDatabase::class.java, "banner.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
