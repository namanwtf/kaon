package io.github.namanwtf.kaon.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.reflect.KMutableProperty1

/** A switch bound to a Boolean property of [KaonPrefs], for example `KaonPrefs::autoCapitalise`. */
@Composable
fun PrefSwitchRow(
    model: PrefsModel,
    @StringRes title: Int,
    prop: KMutableProperty1<KaonPrefs, Boolean>,
    modifier: Modifier = Modifier,
    @StringRes summary: Int? = null,
    enabled: Boolean = true,
) {
    SwitchRow(
        title = stringResource(title),
        checked = model.read { prop.get(this) },
        onCheckedChange = { prop.set(model.prefs, it) },
        modifier = modifier,
        summary = summary?.let { stringResource(it) },
        enabled = enabled,
    )
}
