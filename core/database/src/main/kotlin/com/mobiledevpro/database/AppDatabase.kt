package com.mobiledevpro.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.mobiledevpro.database.dao.ScannedDocumentDao
import com.mobiledevpro.database.entity.ScannedDocumentEntity

@Database(
    entities = [
        ScannedDocumentEntity::class
    ],
    version = 1
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun scannedDocumentDao(): ScannedDocumentDao

    companion object {
        fun buildDatabase(appContext: Context) =
            Room.databaseBuilder(
                appContext,
                AppDatabase::class.java,
                "folioscan.db"
            )
                .fallbackToDestructiveMigration(true)
                .build()
    }
}
