package io.github.namanwtf.kaon.ui.screens

/**
 * The standard edition has none of the offline edition's words (app/src/offline/res): every use is behind
 * [io.github.namanwtf.kaon.Edition.OFFLINE], which is false here, so none is ever read and R8 removes this object.
 */
internal object OfflineWords {
    private const val NONE = 0
    val import get() = NONE
    val version get() = NONE
    val where get() = NONE
    val fromRelease get() = NONE
    val alsoIn get() = NONE
    val how get() = NONE
    val notImported get() = NONE
    val updates get() = NONE
    val sentBody get() = NONE
    val addon get() = NONE
    val backgroundNetwork get() = NONE
}
