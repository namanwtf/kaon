package io.github.namanwtf.kaon.ui.screens

import io.github.namanwtf.kaon.R

/**
 * The offline edition's own words (app/src/offline/res/values/strings_offline.xml), for the shared screens to show where
 * [io.github.namanwtf.kaon.Edition.OFFLINE] is true. The standard edition has none of them (its OfflineWords is never read), so
 * its APK carries none of these strings.
 */
internal object OfflineWords {
    val import get() = R.string.ui_offline_import
    val version get() = R.string.ui_offline_version
    val where get() = R.string.ui_offline_where
    val fromRelease get() = R.string.ui_offline_from_release
    val alsoIn get() = R.string.ui_offline_also_in
    val how get() = R.string.ui_offline_how
    val notImported get() = R.string.ui_offline_err_not_imported
    val updates get() = R.string.ui_offline_updates
    val sentBody get() = R.string.ui_offline_sent_body
    val addon get() = R.string.ui_offline_addon
    val backgroundNetwork get() = R.string.ui_offline_bg_net
}
