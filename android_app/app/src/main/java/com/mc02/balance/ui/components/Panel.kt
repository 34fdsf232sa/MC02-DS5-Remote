package com.mc02.balance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme

/**
 * Clean Swiss typographic top index band per screen:
 * Quiet mono index + bold CJK title + restrained tag over a single bottom hairline.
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
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = index,
                color = p.ink3,
                style = Mc02TextStyles.metricValue.copy(fontWeight = FontWeight.Normal),
                maxLines = 1,
                softWrap = false
            )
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
        }
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
    }
}

/**
 * Calm architectural panel with generous padding, quiet mono index, and hairline dividers.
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surface)
    ) {
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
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
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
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
            .heightIn(min = 38.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (index.isNotBlank()) {
            Text(
                text = index,
                color = p.ink3,
                style = Mc02TextStyles.codeTag,
                maxLines = 1,
                softWrap = false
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
                color = p.ink3,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
