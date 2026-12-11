package top.xieea.musicdl.data.db

import androidx.room.TypeConverter

/** Room type converters for the columns that are not primitives. */
class Converters {

    @TypeConverter
    fun fromStringList(value: List<String>?): String =
        value?.map { it.trim() }?.filter { it.isNotEmpty() }?.joinToString(SEPARATOR) ?: ""

    @TypeConverter
    fun toStringList(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return value.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
    }

    companion object {
        private const val SEPARATOR = ","
    }
}
