package com.mc02.balance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme

enum class PanelVariant {
    /** Pin 2 floating 22dp rounded OLED / Paper hardware card. */
    CARD,
    /** Pin 1 45° diagonal chamfered architectural stage. */
    STAGE,
    /** Edge-to-edge full-bleed surface (ideal inside modal sheets). */
    FLAT
}

/**
 * UI v4 ORBIT TERMINAL × LOSEVA.PRO module index band:
 * - Background: discrete-state oversized [GhostWatermarkLayer] (zero 50 Hz recomposition)
 * - Left: solid circle anchor `●` + 5x7 LED dot-matrix index + crisp title & tag
 * - Right: [OrbitStatusMicroCluster] (Wireframe Globe + Dot-Matrix Arrow + Vertical Status Strip + page accent)
 */
@Composable
fun ModuleIndexBand(
    index: String,
    title: String,
    tag: String,
    modifier: Modifier = Modifier,
    microAccent: MicroAccentKind = MicroAccentKind.NONE,
    watermarkOverride: String? = null
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val orbitStatus = LocalOrbitHeaderStatus.current
    val watermark = watermarkOverride ?: orbitStatus.watermark

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(Mc02ShapeTokens.ChamferStageShape)
            .background(p.stage, Mc02ShapeTokens.ChamferStageShape)
            .border(hairline, p.matrixLine, Mc02ShapeTokens.ChamferStageShape)
    ) {
        // Low-contrast discrete-state ghost watermark behind header
        GhostWatermarkLayer(
            text = watermark,
            alignment = Alignment.CenterStart,
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 10.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Pin 1 circle anchor + Pin 2 5x7 LED dot index
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                OrbitCircleAnchor(
                    size = 9.dp,
                    color = if (orbitStatus.stripTone == OrbitStripTone.DANGER) p.danger else p.spot
                )
                PixelDotHeading(
                    text = index,
                    color = if (p.isDark) p.spot else p.ink,
                    cell = 2.4.dp,
                    dotGap = 0.6.dp,
                    charGapCells = 1
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    color = p.ink,
                    style = Mc02TextStyles.titleModule,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (tag.isNotBlank()) {
                    Text(
                        text = tag,
                        color = p.ink3,
                        style = Mc02TextStyles.microLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OrbitStatusMicroCluster(
                status = orbitStatus,
                accentKind = microAccent
            )
        }
    }
}

/**
 * UI v4 hardware card / chamfered stage container.
 * Default [PanelVariant.CARD] floats as a 22.dp rounded OLED (VOID) or crisp paper (PAPER) card.
 */
@Composable
fun Panel(
    index: Int,
    title: String,
    tag: String = "",
    subtitle: String? = null,
    badgeColor: Color? = null,
    accentShardColor: Color? = null,
    variant: PanelVariant = PanelVariant.CARD,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val shape = when (variant) {
        PanelVariant.CARD -> Mc02ShapeTokens.OledCardShape
        PanelVariant.STAGE -> Mc02ShapeTokens.ChamferStageShape
        PanelVariant.FLAT -> Mc02ShapeTokens.MicroPixelShape
    }
    val containerBg = when (variant) {
        PanelVariant.STAGE -> p.stage
        PanelVariant.CARD, PanelVariant.FLAT -> p.surface
    }
    val outerPad = if (variant == PanelVariant.FLAT) 0.dp else 12.dp
    val borderColor = accentShardColor?.copy(alpha = 0.55f) ?: p.matrixLine

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = outerPad)
            .clip(shape)
            .background(containerBg, shape)
            .then(
                if (variant == PanelVariant.FLAT) Modifier
                else Modifier.border(1.dp, borderColor, shape)
            )
    ) {
        if (variant == PanelVariant.FLAT) {
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
        }
        PanelHeader(
            index = if (index > 0) "%02d".format(index) else "",
            title = title,
            tag = tag,
            badgeColor = badgeColor ?: p.ink3,
            accentShardColor = accentShardColor
        )
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = p.ink2,
                    style = Mc02TextStyles.bodyUi
                )
            }
            content()
        }
        if (variant == PanelVariant.FLAT) {
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
        }
    }
}

@Composable
fun PanelHeader(
    index: String,
    title: String,
    tag: String = "",
    badgeColor: Color = Mc02Theme.palette.ink3,
    accentShardColor: Color? = null,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (accentShardColor != null) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accentShardColor)
            )
        }
        if (index.isNotBlank()) {
            PixelNumeral(
                text = index,
                cell = 2.dp,
                color = if (accentShardColor != null) accentShardColor else p.ink3,
                dotGap = 0.4.dp
            )
        }
        Text(
            text = title,
            color = p.ink,
            style = Mc02TextStyles.titlePanel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (tag.isNotBlank()) {
            Text(
                text = tag,
                color = badgeColor,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
