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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
import io.github.namanwtf.kaon.ui.components.KeyboardPreview
import io.github.namanwtf.kaon.ui.components.SettingsScaffold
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
import io.github.namanwtf.kaon.ui.state.PhotoImport
import io.github.namanwtf.kaon.ui.state.ThemeChoice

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
    "plum" -> R.string.ui_th_name_plum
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
    ThemeLook.FROM_PHOTO -> R.string.ui_th_look_photo
}

/** How many tiles a row of the gallery holds on a screen [width] wide: the same for every family. */
internal fun galleryColumns(width: androidx.compose.ui.unit.Dp): Int = (width / 150.dp).toInt().coerceIn(2, 4)

private val TILE_GAP = 10.dp

/**
 * The theme gallery: every theme as a small keyboard drawn with its real colours and the user's key options, grouped by
 * family, the one in use marked. A tap uses it at once (the preview above and an open keyboard follow). Material You is shown
 * where the phone has it (Android 12+); the photo family holds the photo and a tile to choose another.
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
            val columns = galleryColumns(maxWidth)
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (family in ThemeFamily.entries) {
                    val themes = ThemeGallery.family(family).filter { it.available(sources) || it.id == ThemeGallery.PHOTO }
                    if (themes.isEmpty()) continue
                    Text(
                        stringResource(familyName(family)),
                        Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // the photo family: the photo itself (when there is one), and a tile to choose one or another
                    val cells: List<GalleryTheme?> = if (family == ThemeFamily.PHOTO) {
                        themes.filter { it.available(sources) } + listOf(null)
                    } else {
                        themes
                    }
                    for (row in cells.chunked(columns)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
                            for (g in row) {
                                Box(Modifier.weight(1f)) {
                                    if (g == null) {
                                        AddPhotoTile(replace = sources.photo != null, onClick = onPickPhoto)
                                    } else {
                                        ThemeTile(g, selected = g.id == current, theme = inputs.options.applyTo(g.build(dark, inputs.amoled, sources))) {
                                            ThemeChoice.select(model.prefs, g.id)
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
private fun ThemeTile(
    g: GalleryTheme,
    selected: Boolean,
    theme: io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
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
        // the mark of the theme in use sits by its name, never over the keyboard it is drawn with
        // as tall as the mark, marked or not: the tiles of a row line up
        Row(Modifier.clearAndSetSemantics {}.padding(horizontal = 4.dp).heightIn(min = 19.dp), verticalAlignment = Alignment.Top) {
            if (selected) {
                Box(
                    Modifier.padding(top = 1.dp, end = 4.dp).size(18.dp).clip(CircleShape).background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(13.dp))
                }
            }
            Text(
                name,
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                color = if (selected) scheme.primary else scheme.onSurface,
                // the short row's cells are narrow: one line, cut with an ellipsis, never a word broken in two
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                softWrap = !compact,
            )
        }
        if (!compact) {
            Text(
                look,
                Modifier.clearAndSetSemantics {}.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AddPhotoTile(replace: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (replace) R.string.ui_th_photo_replace else R.string.ui_th_add_photo)
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .testTag(if (replace) THEME_TILE_TAG + "photo_another" else THEME_TILE_TAG + ThemeGallery.PHOTO)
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
        Text(label, Modifier.clearAndSetSemantics {}.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(stringResource(R.string.ui_th_look_photo), Modifier.clearAndSetSemantics {}.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2)
    }
}

/**
 * Appearance's short theme row: the theme in use and a few to try, each a tap away, and the way to all of them. The
 * full gallery, the key shapes and the photo are on their own page ([ThemesScreen]).
 */
@Composable
fun ThemeQuickSection(model: PrefsModel, onOpenThemes: () -> Unit) {
    val context = LocalContext.current
    val inputs = model.read { SystemPalette.inputs(context, this) }
    val current = ThemeResolver.effectiveId(inputs)
    val dark = ThemeResolver.isDark(inputs.mode, inputs.systemDark)
    val sources = ThemeSources(inputs.palette, inputs.photo)
    val quick = remember(current, sources.palette != null, sources.photo != null) {
        val legacy = ThemeResolver.legacyId(inputs.dynamicPref, inputs.palette)
        (listOf(current, legacy) + QUICK_PICKS).distinct()
            .mapNotNull { ThemeGallery.byId(it) }
            .filter { it.available(sources) }
            .take(4)
    }
    val scheme = MaterialTheme.colorScheme
    SettingsGroup {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.ui_th_current),
                Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
            Text(
                stringResource(themeName(current)),
                Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
            )
            val quickLabel = stringResource(R.string.ui_th_quick_description)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cells = quickCells(maxWidth)
                Row(
                    Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = quickLabel },
                    horizontalArrangement = Arrangement.spacedBy(QUICK_GAP),
                ) {
                    val shown = quick.take(cells)
                    for (g in shown) {
                        Box(Modifier.weight(1f)) {
                            ThemeTile(g, selected = g.id == current, theme = inputs.options.applyTo(g.build(dark, inputs.amoled, sources)), compact = true) {
                                ThemeChoice.select(model.prefs, g.id)
                            }
                        }
                    }
                    repeat(cells - shown.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        RowDivider()
        ActionRow(
            title = stringResource(R.string.ui_th_all),
            summary = stringResource(R.string.ui_th_all_summary),
            onClick = onOpenThemes,
        )
    }
}

private val QUICK_GAP = 6.dp

/** The narrowest cell of the short row: room for a theme's name and the mark of the one in use, in one line. */
internal val QUICK_MIN_CELL = 96.dp

/** How many themes the short row shows in a row [width] wide: four, or three where four would be too narrow (a cover screen). */
internal fun quickCells(width: androidx.compose.ui.unit.Dp): Int =
    if ((width - QUICK_GAP * 3) / 4 >= QUICK_MIN_CELL) 4 else 3

/** The themes the short row offers after the one in use and the standard look: one of each kind. */
private val QUICK_PICKS = listOf("aurora", "sage", "black_outline", "dunes")

/**
 * The Themes page: a live keyboard pinned at the top that follows every tap, then the gallery, the key shapes and the photo.
 * On a short screen (a phone on its side) the keyboard scrolls with the rest, so the tiles keep room.
 */
@Composable
fun ThemesScreen(model: PrefsModel, onBack: () -> Unit) {
    val pickPhoto = rememberPhotoPicker(model)
    val state by PhotoImport.state.collectAsState()
    val tall = LocalConfiguration.current.screenHeightDp >= PIN_PREVIEW_FROM_DP
    val preview: @Composable ColumnScope.() -> Unit = { KeyboardPreview(model) }
    SettingsScaffold(stringResource(R.string.ui_th_title), onBack, pinned = if (tall) preview else null) {
        if (!tall) preview()
        ThemeGallerySection(model, pickPhoto)
        KeyShapeSection(model)
        PhotoSection(model, pickPhoto, state == PhotoImport.State.Working, (state as? PhotoImport.State.Failed)?.text)
    }
}

/** From this screen height on, the Themes page keeps its keyboard preview in view. */
private const val PIN_PREVIEW_FROM_DP = 560

/**
 * Keeps the promise about the photo: it is kept while the user browses the themes, and deleted once they go from Appearance
 * and Themes to another page of the settings with another theme chosen, or at the next fresh start of the settings app. Not
 * when they leave the app (they may be trying a theme in a chat), not while the photo picker is open or a photo is coming
 * in, not while another settings window shows those pages, and not when the screen is only recreated (a fold, a turn).
 */
@Composable
fun ThemePhotoTidy(model: PrefsModel, onThemePages: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ThemeChoice.atColdStart(context, model.prefs, onThemePages) }
    if (onThemePages) {
        DisposableEffect(Unit) {
            ThemeChoice.themePages(+1)
            onDispose { ThemeChoice.themePages(-1) }
        }
    }
    // what the previous page was survives a recreation, so a fold on another page is no "leaving"
    var wasOnThemePages by rememberSaveable { mutableStateOf(onThemePages) }
    LaunchedEffect(onThemePages) {
        if (wasOnThemePages && !onThemePages) {
            ThemeChoice.leftThemePages(context, model.prefs)
            PhotoImport.clearProblem()
        }
        wasOnThemePages = onThemePages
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

/**
 * Remembers the photo picker. What it brings back is processed and used by [PhotoImport], in the app's scope: a fold, a turn
 * of the phone or Back while it works loses nothing and leaves nothing unused behind.
 */
@Composable
fun rememberPhotoPicker(model: PrefsModel): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        PhotoImport.picking = false
        if (uri == null) return@rememberLauncherForActivityResult
        PhotoImport.start(context, model.prefs, uri)
    }
    return {
        PhotoImport.pick { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    }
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
                if (model.read { keyboardTheme } != ThemeGallery.PHOTO) {
                    Text(
                        stringResource(R.string.ui_th_photo_kept_hint),
                        Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
