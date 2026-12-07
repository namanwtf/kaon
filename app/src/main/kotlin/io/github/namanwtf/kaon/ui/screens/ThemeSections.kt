package io.github.namanwtf.kaon.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.theme.GalleryTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyCorners
import io.github.namanwtf.kaon.keyboard.theme.KeyGap
import io.github.namanwtf.kaon.keyboard.theme.PhotoBlur
import io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore
import io.github.namanwtf.kaon.keyboard.theme.SystemPalette
import io.github.namanwtf.kaon.keyboard.theme.ThemeFamily
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.keyboard.theme.ThemeLook
import io.github.namanwtf.kaon.keyboard.theme.ThemeResolver
import io.github.namanwtf.kaon.keyboard.theme.ThemeSources
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.AnchoredSection
import io.github.namanwtf.kaon.ui.components.BodyNote
import io.github.namanwtf.kaon.ui.components.DisclosureGroup
import io.github.namanwtf.kaon.ui.components.MiniKeyboard
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider
import io.github.namanwtf.kaon.ui.components.SectionTitle
import io.github.namanwtf.kaon.ui.components.SegmentedChoice
import io.github.namanwtf.kaon.ui.components.SettingsGroup
import io.github.namanwtf.kaon.ui.components.SliderRow
import io.github.namanwtf.kaon.ui.components.settingAnchor
import io.github.namanwtf.kaon.ui.state.SettingGroups
import io.github.namanwtf.kaon.ui.state.ThemeChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The test tag prefix of a gallery tile: `theme_tile_<id>`. */
const val THEME_TILE_TAG = "theme_tile_"

@StringRes
fun themeName(id: String): Int = when (id) {
    ThemeGallery.KAON -> R.string.ui_th_name_kaon
    "kaon_violet" -> R.string.ui_th_name_kaon_violet
    ThemeGallery.MATERIAL_YOU -> R.string.ui_th_name_material_you
    "material_you_vibrant" -> R.string.ui_th_name_material_you_vibrant
    "material_you_muted" -> R.string.ui_th_name_material_you_muted
    "graphite" -> R.string.ui_th_name_graphite
    "sage" -> R.string.ui_th_name_sage
    "rose" -> R.string.ui_th_name_rose
    "sand" -> R.string.ui_th_name_sand
    "ocean" -> R.string.ui_th_name_ocean
    "aurora" -> R.string.ui_th_name_aurora
    "dawn" -> R.string.ui_th_name_dawn
    "lagoon" -> R.string.ui_th_name_lagoon
    "haze" -> R.string.ui_th_name_haze
    "black" -> R.string.ui_th_name_black
    "black_outline" -> R.string.ui_th_name_black_outline
    "high_contrast" -> R.string.ui_th_name_high_contrast
    "high_contrast_yellow" -> R.string.ui_th_name_high_contrast_yellow
    "dunes" -> R.string.ui_th_name_dunes
    "starlight" -> R.string.ui_th_name_starlight
    "tide" -> R.string.ui_th_name_tide
    "linen" -> R.string.ui_th_name_linen
    ThemeGallery.PHOTO -> R.string.ui_th_name_photo
    else -> R.string.ui_th_name_kaon
}

@StringRes
fun familyName(f: ThemeFamily): Int = when (f) {
    ThemeFamily.KAON -> R.string.ui_th_family_kaon
    ThemeFamily.MATERIAL_YOU -> R.string.ui_th_family_material_you
    ThemeFamily.SOLID -> R.string.ui_th_family_solid
    ThemeFamily.GRADIENT -> R.string.ui_th_family_gradient
    ThemeFamily.BLACK -> R.string.ui_th_family_black
    ThemeFamily.HIGH_CONTRAST -> R.string.ui_th_family_high_contrast
    ThemeFamily.NATURE -> R.string.ui_th_family_nature
    ThemeFamily.PHOTO -> R.string.ui_th_family_photo
}

@StringRes
private fun lookName(l: ThemeLook): Int = when (l) {
    ThemeLook.FOLLOWS_MODE -> R.string.ui_th_look_follows
    ThemeLook.ALWAYS_LIGHT -> R.string.ui_th_look_light
    ThemeLook.ALWAYS_DARK -> R.string.ui_th_look_dark
}

/**
 * The theme gallery: every theme as a small keyboard drawn with its real colours and the user's key options, grouped by
 * family, the one in use marked. A tap uses it at once (an open keyboard follows through its preference listener). Material
 * You is shown where the phone has it (Android 12+); the photo tile opens the photo picker until there is a photo.
 */
@Composable
fun ThemeGallerySection(model: PrefsModel, onPickPhoto: () -> Unit) {
    val context = LocalContext.current
    val inputs = model.read { SystemPalette.inputs(context, this) }
    val current = ThemeResolver.effectiveId(inputs)
    val dark = ThemeResolver.isDark(inputs.mode, inputs.systemDark)
    val sources = ThemeSources(inputs.palette, inputs.photo)
    AnchoredSection(stringResource(R.string.ui_th_gallery)) {
        SectionTitle(stringResource(R.string.ui_th_gallery))
        BodyNote(stringResource(R.string.ui_th_gallery_hint))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = (maxWidth / 150.dp).toInt().coerceIn(2, 4)
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (family in ThemeFamily.entries) {
                    val themes = ThemeGallery.family(family).filter { it.available(sources) || it.id == ThemeGallery.PHOTO }
                    if (themes.isEmpty()) continue
                    Text(
                        stringResource(familyName(family)),
                        Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    for (row in themes.chunked(columns)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (g in row) {
                                Box(Modifier.weight(1f)) {
                                    if (g.id == ThemeGallery.PHOTO && !g.available(sources)) {
                                        AddPhotoTile(onPickPhoto)
                                    } else {
                                        ThemeTile(g, selected = g.id == current, theme = inputs.options.applyTo(g.build(dark, inputs.amoled, sources))) {
                                            ThemeChoice.select(context, model.prefs, g.id)
                                        }
                                    }
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

private val TileShape = RoundedCornerShape(16.dp)

@Composable
private fun ThemeTile(g: GalleryTheme, selected: Boolean, theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme, onClick: () -> Unit) {
    val name = stringResource(themeName(g.id))
    val look = stringResource(lookName(g.look))
    val description = stringResource(if (selected) R.string.ui_th_tile_description_selected else R.string.ui_th_tile_description, name, look)
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .testTag(THEME_TILE_TAG + g.id)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            MiniKeyboard(
                theme,
                Modifier
                    .clearAndSetSemantics {}
                    .fillMaxWidth()
                    .aspectRatio(1.45f)
                    .clip(RoundedCornerShape(12.dp))
                    .border(
                        if (selected) BorderStroke(3.dp, scheme.primary) else BorderStroke(1.dp, scheme.outlineVariant),
                        RoundedCornerShape(12.dp),
                    ),
            )
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(16.dp))
                }
            }
        }
        Text(
            name,
            Modifier.clearAndSetSemantics {}.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.primary else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            look,
            Modifier.clearAndSetSemantics {}.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AddPhotoTile(onClick: () -> Unit) {
    val label = stringResource(R.string.ui_th_add_photo)
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .testTag(THEME_TILE_TAG + ThemeGallery.PHOTO)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.45f)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHigh)
                .border(BorderStroke(1.dp, scheme.outlineVariant), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(28.dp))
        }
        Text(label, Modifier.clearAndSetSemantics {}.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(stringResource(R.string.ui_th_look_dark), Modifier.clearAndSetSemantics {}.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

/** Key borders, corners and spacing: they apply on top of any theme, and their defaults change nothing. */
@Composable
fun KeyShapeSection(model: PrefsModel) {
    SectionTitle(stringResource(R.string.ui_th_section_keys))
    SettingsGroup {
        PrefSwitchRow(model, R.string.ui_th_borders, KaonPrefs::keyBorders, summary = R.string.ui_th_borders_summary)
        RowDivider()
        LabelledChoice(
            label = stringResource(R.string.ui_th_corners),
            options = listOf(
                KeyCorners.SQUARE to stringResource(R.string.ui_th_corners_square),
                KeyCorners.SMALL to stringResource(R.string.ui_th_corners_small),
                KeyCorners.DEFAULT to stringResource(R.string.ui_th_corners_default),
                KeyCorners.ROUND to stringResource(R.string.ui_th_corners_round),
            ),
            selected = model.read { KeyCorners.fromId(keyCorners) },
            onSelect = { model.prefs.keyCorners = it.id },
        )
        RowDivider()
        LabelledChoice(
            label = stringResource(R.string.ui_th_gap),
            options = listOf(
                KeyGap.TIGHT to stringResource(R.string.ui_th_gap_tight),
                KeyGap.DEFAULT to stringResource(R.string.ui_th_gap_default),
                KeyGap.WIDE to stringResource(R.string.ui_th_gap_wide),
            ),
            selected = model.read { KeyGap.fromId(keyGap) },
            onSelect = { model.prefs.keyGap = it.id },
        )
    }
}

@Composable
private fun <T> LabelledChoice(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, enabled: Boolean = true) {
    Column(
        Modifier.settingAnchor(label).padding(horizontal = 16.dp, vertical = 14.dp).alpha(if (enabled) 1f else 0.5f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SegmentedChoice(options = options, selected = selected, onSelect = { if (enabled) onSelect(it) })
    }
}

/** What the photo picker brought back; shown under the photo group. */
private enum class PhotoProblem(@StringRes val text: Int) {
    UNREADABLE(R.string.ui_th_photo_unreadable),
    TOO_SMALL(R.string.ui_th_photo_too_small),
    TOO_LARGE(R.string.ui_th_photo_too_large),
}

/** Remembers the photo picker and what happens with its answer: the photo is processed off the main thread, then used. */
@Composable
fun rememberPhotoPicker(model: PrefsModel, onState: (working: Boolean, problem: Int?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        onState(true, null)
        scope.launch {
            val result = withContext(Dispatchers.IO) { PhotoThemeStore.import(context, uri) }
            when (result) {
                is PhotoThemeStore.Result.Saved -> {
                    ThemeChoice.select(context, model.prefs, ThemeGallery.PHOTO)
                    onState(false, null)
                }
                PhotoThemeStore.Result.Unreadable -> onState(false, PhotoProblem.UNREADABLE.text)
                PhotoThemeStore.Result.TooSmall -> onState(false, PhotoProblem.TOO_SMALL.text)
                PhotoThemeStore.Result.TooLarge -> onState(false, PhotoProblem.TOO_LARGE.text)
            }
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** The photo theme's own rows, folded away by default: choose or remove the photo, darken it, soften it. */
@Composable
fun PhotoSection(model: PrefsModel, pickPhoto: () -> Unit, working: Boolean, @StringRes problem: Int?) {
    val context = LocalContext.current
    // read through the model: choosing or removing the photo always writes the theme preference, so this is asked again
    val hasPhoto = model.read { keyboardTheme.let { PhotoThemeStore.exists(context) } }
    DisclosureGroup(
        id = SettingGroups.APPEARANCE_PHOTO,
        title = stringResource(R.string.ui_th_photo_group),
        summary = stringResource(R.string.ui_th_photo_group_summary),
    ) {
        SettingsGroup {
            ActionRow(
                title = stringResource(if (hasPhoto) R.string.ui_th_photo_replace else R.string.ui_th_photo_choose),
                summary = stringResource(R.string.ui_th_photo_choose_summary),
                onClick = pickPhoto,
                enabled = !working,
                // the jump of settings search looks for "Choose a photo": it is this row whatever it says now
                modifier = Modifier.settingAnchor(stringResource(R.string.ui_th_photo_choose)),
            )
            if (working || problem != null) {
                Text(
                    stringResource(problem ?: R.string.ui_th_photo_working),
                    Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            if (hasPhoto) {
                RowDivider()
                ActionRow(
                    title = stringResource(R.string.ui_th_photo_remove),
                    summary = stringResource(R.string.ui_th_photo_remove_summary),
                    onClick = { ThemeChoice.removePhoto(context, model.prefs) },
                    destructive = true,
                )
            }
            RowDivider()
            val dim = model.read { photoDim }
            SliderRow(
                title = stringResource(R.string.ui_th_photo_dim),
                valueText = stringResource(R.string.ui_value_percent, dim),
                value = dim,
                range = KaonPrefs.MIN_PHOTO_DIM..KaonPrefs.MAX_PHOTO_DIM,
                step = 5,
                onValueChange = { model.prefs.photoDim = it },
                summary = if (hasPhoto) null else stringResource(R.string.ui_th_photo_needs_photo),
                enabled = hasPhoto,
            )
            RowDivider()
            LabelledChoice(
                label = stringResource(R.string.ui_th_photo_blur),
                options = listOf(
                    PhotoBlur.LIGHT to stringResource(R.string.ui_th_photo_blur_light),
                    PhotoBlur.MEDIUM to stringResource(R.string.ui_th_photo_blur_medium),
                    PhotoBlur.STRONG to stringResource(R.string.ui_th_photo_blur_strong),
                ),
                selected = model.read { PhotoBlur.fromId(photoBlur) },
                onSelect = { model.prefs.photoBlur = it.id },
                enabled = hasPhoto,
            )
        }
    }
}
