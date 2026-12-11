package top.xieea.musicdl.data.settings

import top.xieea.musicdl.core.model.TargetMode

/**
 * Chooses the effective target mode for the running Android version.
 *
 * Pure (no Android imports) so the mapping can be unit tested on the JVM; call
 * sites pass `Build.VERSION.SDK_INT`.
 */
object TargetModes {

    /** Android 10 (Q) introduced scoped storage and the MediaStore Downloads collection. */
    const val SCOPED_STORAGE_MIN_SDK: Int = 29

    fun defaultForSdk(sdkInt: Int): TargetMode =
        if (sdkInt >= SCOPED_STORAGE_MIN_SDK) {
            TargetMode.MEDIASTORE_DOWNLOAD_MUSIC
        } else {
            TargetMode.LEGACY_PUBLIC
        }

    /** Downgrades MediaStore mode on API < 29 devices, where the collection does not exist. */
    fun effectiveForSdk(mode: TargetMode, sdkInt: Int): TargetMode =
        if (sdkInt < SCOPED_STORAGE_MIN_SDK && mode == TargetMode.MEDIASTORE_DOWNLOAD_MUSIC) {
            TargetMode.LEGACY_PUBLIC
        } else {
            mode
        }

    /**
     * Resolves the persisted mode name. Unknown/corrupt values and a SAF mode
     * without a picked tree fall back to the platform default instead of
     * crashing or writing somewhere the user cannot see.
     */
    fun resolve(storedName: String?, sdkInt: Int, treeUri: String): TargetMode {
        val parsed = storedName
            ?.trim()
            ?.uppercase()
            ?.let { name -> TargetMode.entries.firstOrNull { it.name == name } }
        val base = parsed ?: defaultForSdk(sdkInt)
        val usable = if (base == TargetMode.SAF_TREE && treeUri.isBlank()) defaultForSdk(sdkInt) else base
        return effectiveForSdk(usable, sdkInt)
    }
}
