package com.mc02.balance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme

/**
 * Pin 2 inspired asymmetric 2-zone top index band per screen:
 * Left 20% = solid cobalt fill with oversized 5x7 white PixelNumeral ("01".."05");
 * Right 80% = surface knockout with CJK module title + uppercase Latin/protocol code tag.
 */
@Composable
fun ModuleIndexBand(
    index: String,
    title: String,
    tag: String,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .weight(0.20f)
                    .fillMaxHeight()
                    .background(p.cobalt)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                PixelNumeral(
                    text = index,
                    cell = 6.dp,
                    color = Color.White
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .background(p.matrixLine)
                    .padding(start = hairline)
            )
            Column(
                modifier = Modifier
                    .weight(0.80f)
                    .fillMaxHeight()
                    .background(p.surface)
                    .padding(horizontal = Mc02Dimens.ContentInset, vertical = 10.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    color = p.ink,
                    style = Mc02TextStyles.titleModule,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = tag,
                    color = p.ink2,
                    style = Mc02TextStyles.codeTag,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
        }
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
    }
}

/**
 * Full-bleed MATRIX // VOID panel with 1px top/bottom matrix borders, 32.dp header strip
 * with small cobalt index square, and Pin 1 void breathing spacing outside.
 */
@Composable
fun Panel(
    index: Int,
    title: String,
    tag: String = "",
    subtitle: String? = null,
    badgeColor: Color? = null,
    accentShardColor: Color? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val badgeBg = badgeColor ?: p.cobalt

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surface)
    ) {
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
        PanelHeader(
            index = "%02d".format(index),
            title = title,
            tag = tag,
            badgeColor = badgeBg,
            accentShardColor = accentShardColor
        )
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Mc02Dimens.ContentInset),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
    }
}

@Composable
fun PanelHeader(
    index: String,
    title: String,
    tag: String = "",
    badgeColor: Color = Mc02Theme.palette.cobalt,
    accentShardColor: Color? = null,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 34.dp)
            .drawBehind {
                if (accentShardColor != null) {
                    val shardW = 28.dp.toPx()
                    val slant = 12.dp.toPx()
                    val path = Path().apply {
                        moveTo(size.width - shardW, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        lineTo(size.width - shardW - slant, size.height)
                        close()
                    }
                    drawPath(path, accentShardColor.copy(alpha = 0.28f))
                }
            }
            .padding(horizontal = Mc02Dimens.ContentInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (index.isNotBlank()) {
            Box(
                modifier = Modifier
                    .size(width = 20.dp, height = 18.dp)
                    .background(badgeColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = index,
                    color = Color.White,
                    style = Mc02TextStyles.metricCompact.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    softWrap = false
                )
            }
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
                color = p.ink3,
                style = Mc02TextStyles.codeTag,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
